package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.AssetCheck;
import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.mapper.AssetCheckDetailMapper;
import com.yuanhang.asset.asset.mapper.AssetCheckMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.service.CheckRules;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.common.TableData;
import com.yuanhang.asset.common.Validate;
import com.yuanhang.asset.security.RequirePerm;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/asset/check")
public class AssetCheckController {

    private final AssetCheckMapper checkMapper;
    private final AssetCheckDetailMapper detailMapper;
    private final AssetInfoMapper assetInfoMapper;

    public AssetCheckController(AssetCheckMapper checkMapper, AssetCheckDetailMapper detailMapper,
                                AssetInfoMapper assetInfoMapper) {
        this.checkMapper = checkMapper;
        this.detailMapper = detailMapper;
        this.assetInfoMapper = assetInfoMapper;
    }

    @GetMapping("/list")
    @RequirePerm("asset:check:list")
    public Result<TableData<AssetCheck>> list(@RequestParam(defaultValue = "") String keyword,
                                              @RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "10") int size) {
        int offset = (page - 1) * size;
        List<AssetCheck> records = checkMapper.selectPage(keyword, offset, size);
        return Result.ok(TableData.of(records, checkMapper.countPage(keyword)));
    }

    @PostMapping
    @RequirePerm("asset:check:add")
    public Result<Void> add(@RequestBody AssetCheck check, HttpServletRequest request) {
        String name = Validate.required(check.getCheckName(), "盘点名称");
        Validate.maxLength(name, 100, "盘点名称");
        Validate.required(check.getCheckTime(), "盘点日期");
        check.setCheckName(name);
        check.setStatus("0");
        check.setCreateBy((String) request.getAttribute("username"));
        checkMapper.insert(check);
        return Result.ok();
    }

    @PutMapping
    @RequirePerm("asset:check:edit")
    public Result<Void> edit(@RequestBody AssetCheck check) {
        if (check.getCheckId() == null) {
            throw new BizException(ErrorCode.PARAM_ID_MISSING, "缺少盘点单 ID");
        }
        Validate.maxLength(check.getCheckName(), 100, "盘点名称");
        checkMapper.update(check);
        return Result.ok();
    }

    @DeleteMapping("/{ids}")
    @RequirePerm("asset:check:remove")
    public Result<Void> remove(@PathVariable String ids) {
        List<Long> idList = Arrays.stream(ids.split(",")).map(Long::valueOf).toList();
        for (Long id : idList) {
            detailMapper.deleteByCheckId(id);
        }
        checkMapper.deleteByIds(idList);
        return Result.ok();
    }

    /** 生成盘点明细：G7 范围 = 未报废 + 可选部门/分类过滤，默认账实相符 */
    @PostMapping("/{id}/generate")
    @RequirePerm("asset:check:edit")
    public Result<Map<String, Object>> generate(@PathVariable Long id) {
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
            d.setResult("正常");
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
        return Result.ok(out);
    }

    private String scopeText(AssetCheck check) {
        String cat = check.getScopeCategory() == null || check.getScopeCategory().isBlank() ? null : check.getScopeCategory();
        String dept = check.getDepartmentId() == null ? null : String.valueOf(check.getDepartmentId());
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

    @GetMapping("/{id}/details")
    @RequirePerm("asset:check:list")
    public Result<List<AssetCheckDetail>> details(@PathVariable Long id) {
        return Result.ok(detailMapper.selectByCheckId(id));
    }

    /** 核录一条明细：根据实际状态自动判定结果 */
    @PutMapping("/detail")
    @RequirePerm("asset:check:edit")
    public Result<Void> record(@RequestBody AssetCheckDetail body) {
        AssetCheckDetail detail = detailMapper.selectById(body.getDetailId());
        if (detail == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "明细不存在");
        }
        if ("1".equals(mustGet(detail.getCheckId()).getStatus())) {
            throw new BizException(ErrorCode.STATE_TERMINAL, "盘点单已完成并锁定，不能修改核录");
        }
        String actual = Validate.required(body.getActualStatus(), "实盘状态");
        Validate.oneOf(actual, java.util.Set.of("正常", "在用", "借出", "维修中", "缺失", "毁损"), "实盘状态");
        detail.setActualStatus(actual);
        detail.setResult(CheckRules.judge(detail.getExpectedStatus(), actual));
        detail.setRemark(body.getRemark());
        detailMapper.updateActual(detail);
        return Result.ok();
    }

    /** 完成盘点：按明细汇总差异并关闭盘点单（分类计数之和 == 明细总数） */
    @PutMapping("/{id}/finish")
    @RequirePerm("asset:check:edit")
    public Result<AssetCheck> finish(@PathVariable Long id) {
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
        // 结算前不变量：四类判定之和必须等于明细总数（有明细判定为 null/未知值时不放行）
        CheckRules.assertBalanced(details.size(), matched, missing, damaged, abnormal);
        AssetCheck patch = new AssetCheck();
        patch.setCheckId(id);
        patch.setTotalCount(details.size());
        patch.setMatchedCount(matched);
        patch.setMissingCount(missing);
        patch.setDamagedCount(damaged);
        patch.setAbnormalCount(abnormal);
        patch.setSurplusCount(0);
        patch.setStatus("1");
        checkMapper.update(patch);

        // N5：本次盘点覆盖到的资产回写"最近盘点日期"
        if (!details.isEmpty()) {
            List<Long> assetIds = details.stream().map(AssetCheckDetail::getAssetId).toList();
            String checkDate = check.getCheckTime() == null
                    ? java.time.LocalDate.now().toString() : check.getCheckTime().toString();
            assetInfoMapper.markChecked(assetIds, checkDate);
        }
        return Result.ok(checkMapper.selectById(id));
    }

    private AssetCheck mustGet(Long id) {
        AssetCheck check = checkMapper.selectById(id);
        if (check == null) {
            throw new BizException(404, "盘点单不存在");
        }
        return check;
    }

    private static final Map<String, String> STATUS_TEXT = Map.of(
            "0", "在用", "1", "借出", "2", "维修中"
    );
}
