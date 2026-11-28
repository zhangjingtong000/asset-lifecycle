package com.yuanhang.asset.asset.service;

import com.yuanhang.asset.asset.entity.AssetCheck;
import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.AssetScrap;
import com.yuanhang.asset.asset.mapper.AssetCheckDetailMapper;
import com.yuanhang.asset.asset.mapper.AssetCheckMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.mapper.AssetScrapMapper;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 盘点业务：生成明细 / 结算 / 删除盘点单。
 *
 * <p>这三个动作都会写两张以上的表（盘点单 + 明细，结算还会写资产台账与处置单），
 * 因此统一收敛到本服务并在方法级开启事务，Controller 只做参数与权限。
 *
 * <p>结算不变量有两条：
 * <ol>
 *   <li>四类判定计数之和 == 明细总数（CheckRules.assertBalanced）；</li>
 *   <li>盘点范围内的资产必须全部出现在明细中（CheckRules.assertScopeCovered），
 *       否则「少盘」会以平账结算，漏盘资产从账面上消失。</li>
 * </ol>
 * <p>盘盈（明细里出现台账不存在的资产）不再被静默丢弃：结算时按台账编号规则补建台账记录，
 * 实盘编号留痕在备注里；盘亏 / 毁损为台账内资产生成一张待审批处置单，进入既有报废审批流程。
 * 三类写入与盘点单状态推进在同一事务内完成。
 */
@Service
public class AssetCheckService {

    private static final Map<String, String> STATUS_TEXT = Map.of(
            "0", "在用", "1", "借出", "2", "维修中"
    );

    /** 盘盈入账补建的台账记录落在未分类，由资产管理员后续补充档案 */
    private static final String SURPLUS_CATEGORY = "未分类";

    /** 账外资产的账面状态占位：台账里没有这条资产，界面据此与在册资产区分 */
    private static final String EXPECTED_SURPLUS = "未入账";

    private final AssetCheckMapper checkMapper;
    private final AssetCheckDetailMapper detailMapper;
    private final AssetInfoMapper assetInfoMapper;
    private final AssetScrapMapper scrapMapper;

    public AssetCheckService(AssetCheckMapper checkMapper, AssetCheckDetailMapper detailMapper,
                             AssetInfoMapper assetInfoMapper, AssetScrapMapper scrapMapper) {
        this.checkMapper = checkMapper;
        this.detailMapper = detailMapper;
        this.assetInfoMapper = assetInfoMapper;
        this.scrapMapper = scrapMapper;
    }

    private AssetCheck mustGet(Long id) {
        AssetCheck check = checkMapper.selectById(id);
        if (check == null) {
            throw new BizException(404, "盘点单不存在");
        }
        return check;
    }

    /** 生成盘点明细：范围 = 未报废 + 可选部门/分类过滤，默认账实相符 */
    @Transactional
    public Map<String, Object> generate(Long id) {
        AssetCheck check = mustGet(id);
        if (!"0".equals(check.getStatus())) {
            throw new BizException(400, "盘点单已完成，不能重新生成明细");
        }
        List<AssetInfo> assets = assetInfoMapper.selectAllActive(check.getDepartmentId(), check.getScopeCategory());
        List<AssetCheckDetail> details = new ArrayList<>();
        for (AssetInfo a : assets) {
            AssetCheckDetail d = new AssetCheckDetail();
            d.setCheckId(id);
            d.setAssetId(a.getAssetId());
            d.setExpectedStatus(STATUS_TEXT.getOrDefault(a.getStatus(), "在用"));
            d.setActualStatus(d.getExpectedStatus());
            d.setResult(CheckRules.R_MATCH);
            details.add(d);
        }
        detailMapper.deleteByCheckId(id);
        if (!details.isEmpty()) {
            detailMapper.insertBatch(details);
        }

        AssetCheck patch = new AssetCheck();
        patch.setCheckId(id);
        patch.setTotalCount(details.size());
        checkMapper.update(patch);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generated", details.size());
        out.put("scope", scopeText(check));
        return out;
    }

    /**
     * 完成盘点：按明细汇总差异、把差异落到台账与处置单，最后关闭盘点单。
     *
     * <p>结算前依次校验「四类之和 == 明细数」与「范围资产全部覆盖」，校验通过后：
     * 账外资产补建台账（盘盈入账），盘亏 / 毁损资产生成待审批处置单。
     * 这些写入与盘点单状态推进同属一个事务，任一步失败整体回滚。
     */
    @Transactional
    public AssetCheck finish(Long id) {
        AssetCheck check = mustGet(id);
        if (!"0".equals(check.getStatus())) {
            throw new BizException(400, "盘点单已完成");
        }
        List<AssetCheckDetail> details = detailMapper.selectByCheckId(id);
        int matched = 0;
        int missing = 0;
        int damaged = 0;
        int abnormal = 0;
        for (AssetCheckDetail d : details) {
            switch (String.valueOf(d.getResult())) {
                case CheckRules.R_MATCH -> matched++;
                case CheckRules.R_MISSING -> missing++;
                case CheckRules.R_DAMAGED -> damaged++;
                case CheckRules.R_ABNORMAL -> abnormal++;
                default -> { }
            }
        }
        // 不变量①：四类判定之和必须等于明细总数（有明细判定为 null/未知值时不放行）
        CheckRules.assertBalanced(details.size(), matched, missing, damaged, abnormal);

        // 不变量②：盘点范围必须被明细完整覆盖；返回值是明细里范围外的资产（候选盘盈）
        List<Long> scopeIds = assetInfoMapper.selectAllActive(check.getDepartmentId(), check.getScopeCategory())
                .stream().map(AssetInfo::getAssetId).toList();
        List<Long> detailAssetIds = details.stream().map(AssetCheckDetail::getAssetId).toList();
        List<Long> outOfScope = CheckRules.assertScopeCovered(scopeIds, detailAssetIds);

        // 盘盈：明细里出现、但台账中不存在该资产的（账外资产），按台账规则补建台账记录并计数。
        // 台账里有、只是不在本次范围（部门 / 分类不匹配）的资产不算盘盈，不入账也不计数。
        List<AssetInfo> surplusAssets = new ArrayList<>();
        for (Long assetId : outOfScope) {
            if (assetInfoMapper.selectById(assetId) == null) {
                surplusAssets.add(buildSurplusAsset(check, assetId));
            }
        }
        for (AssetInfo surplusAsset : surplusAssets) {
            assetInfoMapper.insert(surplusAsset);
        }
        int surplus = surplusAssets.size();

        // 盘亏 / 毁损：为台账内资产生成一张待审批处置单，走既有报废审批流程；
        // 同一资产已有待审批单时跳过，避免多条盘点重复堆单。
        int scrapCreated = 0;
        LocalDateTime now = LocalDateTime.now();
        for (AssetCheckDetail d : details) {
            String result = String.valueOf(d.getResult());
            boolean isMissing = CheckRules.R_MISSING.equals(result);
            boolean isDamaged = CheckRules.R_DAMAGED.equals(result);
            if (!isMissing && !isDamaged) {
                continue;
            }
            AssetInfo asset = assetInfoMapper.selectById(d.getAssetId());
            if (asset == null || scrapMapper.countPendingByAsset(d.getAssetId()) > 0) {
                continue;
            }
            AssetScrap scrap = new AssetScrap();
            scrap.setAssetId(d.getAssetId());
            scrap.setScrapReason("盘点单《" + check.getCheckName() + "》"
                    + (isMissing ? "盘亏：实盘未找到该资产" : "毁损：实盘确认已损坏") + "，申请处置");
            scrap.setNetValueAtScrap(asset.getNetValue() == null ? BigDecimal.ZERO : asset.getNetValue());
            scrap.setApplyTime(now);
            scrap.setStatus("0");
            scrap.setCreateBy(check.getCreateBy());
            scrap.setRemark("由盘点结算自动生成（盘点单 ID " + check.getCheckId() + "）");
            scrapMapper.insert(scrap);
            scrapCreated++;
        }

        AssetCheck patch = new AssetCheck();
        patch.setCheckId(id);
        patch.setTotalCount(details.size());
        patch.setMatchedCount(matched);
        patch.setMissingCount(missing);
        patch.setDamagedCount(damaged);
        patch.setAbnormalCount(abnormal);
        patch.setSurplusCount(surplus);
        patch.setStatus("1");
        checkMapper.update(patch);

        // 本次盘点覆盖到的资产回写"最近盘点日期"
        if (!details.isEmpty()) {
            List<Long> assetIds = details.stream().map(AssetCheckDetail::getAssetId).toList();
            String checkDate = check.getCheckTime() == null
                    ? LocalDate.now().toString() : check.getCheckTime().toString();
            assetInfoMapper.markChecked(assetIds, checkDate);
        }
        return checkMapper.selectById(id);
    }

    /**
     * 录入盘点范围外的资产（盘盈候选）：明细里出现、台账中不存在的实盘编号。
     *
     * <p>这是盘盈在 HTTP 流程下的唯一入口。写入一条明细后，结算时
     * 的覆盖率校验会把它识别为「范围外资产」，再按台账是否存在判定盘盈，
     * 从而进入 {@link #finish(Long)} 的补建台账分支——否则 {@code surplus_count} 恒为 0。
     *
     * <p>只接受台账中不存在的实盘编号：在册但不在本次范围的资产不是盘盈，
     * 允许录入只会让「范围外」的在册资产被误当成账外资产重复入账。
     *
     * @param checkId 盘点单 ID
     * @param assetId 实盘编号（离线标签上的编号，非台账主键）
     * @param remark  备注
     * @return 写入的明细（含自增主键）
     */
    @Transactional
    public AssetCheckDetail addSurplusDetail(Long checkId, Long assetId, String remark) {
        AssetCheck check = mustGet(checkId);
        if (!"0".equals(check.getStatus())) {
            throw new BizException(ErrorCode.STATE_TERMINAL, "盘点单已完成并锁定，不能再录入账外资产");
        }
        if (assetId == null || assetId <= 0) {
            throw new BizException(ErrorCode.PARAM_ID_MISSING, "缺少实盘编号");
        }
        if (assetInfoMapper.selectById(assetId) != null) {
            throw new BizException(ErrorCode.STATE_CONFLICT,
                    "资产 " + assetId + " 已在台账中，不属于盘盈；请按盘点范围重新生成明细");
        }
        List<AssetCheckDetail> existing = detailMapper.selectByCheckId(checkId);
        for (AssetCheckDetail d : existing) {
            if (assetId.equals(d.getAssetId())) {
                throw new BizException(ErrorCode.DUPLICATE,
                        "实盘编号 " + assetId + " 已录入本盘点单，请勿重复登记");
            }
        }
        AssetCheckDetail detail = new AssetCheckDetail();
        detail.setCheckId(checkId);
        detail.setAssetId(assetId);
        detail.setExpectedStatus(EXPECTED_SURPLUS);
        detail.setActualStatus("正常");
        detail.setResult(CheckRules.R_MATCH);
        detail.setRemark(remark == null || remark.isBlank() ? "账外资产，实盘发现" : remark);
        detailMapper.insertOne(detail);

        AssetCheck patch = new AssetCheck();
        patch.setCheckId(checkId);
        patch.setTotalCount(existing.size() + 1);
        checkMapper.update(patch);
        return detail;
    }

    /** 删除盘点单：先删明细再删主表，两条 DELETE 必须同事务 */
    @Transactional
    public void remove(List<Long> ids) {
        for (Long id : ids) {
            detailMapper.deleteByCheckId(id);
        }
        checkMapper.deleteByIds(ids);
    }

    /**
     * 盘盈入账：账外资产按台账编号规则补建一条记录。
     * 编号取 {@code PY<盘点单ID>-<实盘编号>}，保证同一盘点单内唯一且可追溯到发现它的那次盘点；
     * 原实盘编号与盘点单写进备注，方便与线下实物标签对账。
     */
    private AssetInfo buildSurplusAsset(AssetCheck check, Long scannedAssetId) {
        AssetInfo asset = new AssetInfo();
        asset.setAssetCode("PY" + check.getCheckId() + "-" + scannedAssetId);
        asset.setAssetName("盘盈资产（实盘编号 " + scannedAssetId + "）");
        asset.setCategory(SURPLUS_CATEGORY);
        asset.setPurchasePrice(BigDecimal.ZERO);
        asset.setNetValue(BigDecimal.ZERO);
        asset.setMonthlyDepre(BigDecimal.ZERO);
        asset.setStatus("0");
        asset.setCreateBy(check.getCreateBy());
        asset.setRemark("盘点单《" + check.getCheckName() + "》（ID " + check.getCheckId()
                + "）盘盈入账，实盘编号 " + scannedAssetId);
        return asset;
    }

    private String scopeText(AssetCheck check) {
        String cat = check.getScopeCategory() == null || check.getScopeCategory().isBlank()
                ? null : check.getScopeCategory();
        Long dept = check.getDepartmentId();
        if (cat == null && dept == null) {
            return "全部资产";
        }
        StringBuilder sb = new StringBuilder();
        if (dept != null) {
            sb.append("部门#").append(dept);
        }
        if (cat != null) {
            if (sb.length() > 0) {
                sb.append(" / ");
            }
            sb.append("分类 ").append(cat);
        }
        return sb.toString();
    }
}
