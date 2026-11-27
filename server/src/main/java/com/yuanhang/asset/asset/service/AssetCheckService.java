package com.yuanhang.asset.asset.service;

import com.yuanhang.asset.asset.entity.AssetCheck;
import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.mapper.AssetCheckDetailMapper;
import com.yuanhang.asset.asset.mapper.AssetCheckMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.common.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 盘点业务：生成明细 / 结算 / 删除盘点单。
 *
 * <p>这三个动作都会写两张以上的表（盘点单 + 明细，结算还会回写资产台账），
 * 因此统一收敛到本服务并在方法级开启事务，Controller 只做参数与权限。
 *
 * <p>结算不变量有两条：
 * <ol>
 *   <li>四类判定计数之和 == 明细总数（CheckRules.assertBalanced）；</li>
 *   <li>盘点范围内的资产必须全部出现在明细中（CheckRules.assertScopeCovered），
 *       否则「少盘」会以平账结算，漏盘资产从账面上消失。</li>
 * </ol>
 * 盘盈（明细里出现台账不存在的资产）不再被静默丢弃：逐条确认后写入 surplus_count。
 */
@Service
public class AssetCheckService {

    private static final Map<String, String> STATUS_TEXT = Map.of(
            "0", "在用", "1", "借出", "2", "维修中"
    );

    private final AssetCheckMapper checkMapper;
    private final AssetCheckDetailMapper detailMapper;
    private final AssetInfoMapper assetInfoMapper;

    public AssetCheckService(AssetCheckMapper checkMapper, AssetCheckDetailMapper detailMapper,
                             AssetInfoMapper assetInfoMapper) {
        this.checkMapper = checkMapper;
        this.detailMapper = detailMapper;
        this.assetInfoMapper = assetInfoMapper;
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
     * 完成盘点：按明细汇总差异并关闭盘点单。
     * 结算前依次校验「四类之和 == 明细数」与「范围资产全部覆盖」，再把盘盈数落库。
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

        // 盘盈：明细里出现、但台账中不存在该资产的（账外资产），逐条确认后计数
        int surplus = 0;
        for (Long assetId : outOfScope) {
            if (assetInfoMapper.selectById(assetId) == null) {
                surplus++;
            }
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

        // N5：本次盘点覆盖到的资产回写"最近盘点日期"
        if (!details.isEmpty()) {
            List<Long> assetIds = details.stream().map(AssetCheckDetail::getAssetId).toList();
            String checkDate = check.getCheckTime() == null
                    ? java.time.LocalDate.now().toString() : check.getCheckTime().toString();
            assetInfoMapper.markChecked(assetIds, checkDate);
        }
        return checkMapper.selectById(id);
    }

    /** 删除盘点单：先删明细再删主表，两条 DELETE 必须同事务 */
    @Transactional
    public void remove(List<Long> ids) {
        for (Long id : ids) {
            detailMapper.deleteByCheckId(id);
        }
        checkMapper.deleteByIds(ids);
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
