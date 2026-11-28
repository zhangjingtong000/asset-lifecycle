package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.AssetBorrow;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.AssetRepair;
import com.yuanhang.asset.asset.entity.AssetScrap;
import com.yuanhang.asset.asset.entity.AssetTransfer;
import com.yuanhang.asset.asset.mapper.AssetBorrowMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.mapper.AssetRepairMapper;
import com.yuanhang.asset.asset.mapper.AssetScrapMapper;
import com.yuanhang.asset.asset.mapper.AssetTransferMapper;
import com.yuanhang.asset.asset.service.AssetFlowService;
import com.yuanhang.asset.asset.service.DepreService;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/asset/info")
public class AssetInfoController {

    private final AssetInfoMapper assetInfoMapper;
    private final AssetBorrowMapper borrowMapper;
    private final AssetRepairMapper repairMapper;
    private final AssetScrapMapper scrapMapper;
    private final AssetTransferMapper transferMapper;
    private final DepreService depreService;
    private final AssetFlowService flowService;

    public AssetInfoController(AssetInfoMapper assetInfoMapper,
                               AssetBorrowMapper borrowMapper,
                               AssetRepairMapper repairMapper,
                               AssetScrapMapper scrapMapper,
                               AssetTransferMapper transferMapper,
                               DepreService depreService,
                               AssetFlowService flowService) {
        this.assetInfoMapper = assetInfoMapper;
        this.borrowMapper = borrowMapper;
        this.repairMapper = repairMapper;
        this.scrapMapper = scrapMapper;
        this.transferMapper = transferMapper;
        this.depreService = depreService;
        this.flowService = flowService;
    }

    @GetMapping("/list")
    @RequirePerm("asset:info:list")
    public Result<TableData<AssetInfo>> list(@RequestParam(defaultValue = "") String keyword,
                                             @RequestParam(defaultValue = "") String category,
                                             @RequestParam(defaultValue = "") String status,
                                             @RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "10") int size) {
        int offset = (page - 1) * size;
        List<AssetInfo> records = assetInfoMapper.selectPage(keyword, category, status, offset, size);
        return Result.ok(TableData.of(records, assetInfoMapper.countPage(keyword, category, status)));
    }

    @GetMapping("/depreciation/preview")
    @RequirePerm("asset:info:list")
    public Result<Map<String, Object>> depreciationPreview(@RequestParam BigDecimal price,
                                                           @RequestParam Integer life,
                                                           @RequestParam(defaultValue = "1") String method,
                                                           @RequestParam(required = false) LocalDate purchaseDate) {
        return Result.ok(depreService.compute(price, life, method, purchaseDate));
    }

    @GetMapping("/{id}/depreciation")
    @RequirePerm("asset:info:list")
    public Result<Map<String, Object>> depreciation(@PathVariable Long id) {
        AssetInfo asset = assetInfoMapper.selectById(id);
        if (asset == null) {
            throw new BizException(404, "资产不存在");
        }
        Map<String, Object> result = depreService.compute(
                asset.getPurchasePrice(), asset.getUsefulLife(),
                asset.getDepreciationMethod(), asset.getPurchaseDate());
        result.put("assetName", asset.getAssetName());
        result.put("assetCode", asset.getAssetCode());
        return Result.ok(result);
    }

    private String fmtTime(Object t) {
        if (t == null) {
            return "时间未登记";
        }
        String s = String.valueOf(t).replace('T', ' ');
        return s.length() >= 16 ? s.substring(0, 16) : s;
    }

    /** 折旧曲线：已计提实线 + 未来预测，供卡片 sparkline */
    @GetMapping("/{id}/depre-curve")
    @RequirePerm("asset:info:list")
    public Result<Map<String, Object>> depreCurve(@PathVariable Long id) {
        AssetInfo asset = assetInfoMapper.selectById(id);
        if (asset == null) {
            throw new BizException(404, "资产不存在");
        }
        return Result.ok(depreService.curve(
                asset.getPurchasePrice(), asset.getUsefulLife(),
                asset.getDepreciationMethod(), asset.getPurchaseDate()));
    }

    /** 资产 360°：基本信息 + 全生命周期时间线（登记/借用/归还/调拨/维修/报废合并倒序） */
    @GetMapping("/{id}/timeline")
    @RequirePerm("asset:info:list")
    public Result<Map<String, Object>> timeline(@PathVariable Long id) {
        AssetInfo asset = assetInfoMapper.selectById(id);
        if (asset == null) {
            throw new BizException(404, "资产不存在");
        }
        List<Map<String, Object>> timeline = new ArrayList<>();

        Map<String, Object> registered = new LinkedHashMap<>();
        registered.put("time", fmtTime(asset.getCreateTime()));
        registered.put("type", "登记");
        registered.put("cls", "info");
        registered.put("text", "资产登记入账，原值 ¥" + asset.getPurchasePrice());
        timeline.add(registered);

        for (AssetTransfer t : transferMapper.selectByAsset(id)) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("time", fmtTime(t.getCreateTime()));
            e.put("type", "调拨");
            e.put("cls", "info");
            StringBuilder text = new StringBuilder("调拨：");
            boolean any = false;
            if (t.getToDept() != null) {
                text.append("部门 → ").append(t.getToDeptName() == null ? t.getToDept() : t.getToDeptName());
                any = true;
            }
            if (t.getToLocation() != null && !t.getToLocation().isBlank()) {
                if (any) {
                    text.append("，");
                }
                text.append("位置 → ").append(t.getToLocation());
                any = true;
            }
            if (t.getReason() != null && !t.getReason().isBlank()) {
                text.append("（").append(t.getReason()).append("）");
            }
            if (!any) {
                text.append("信息变更");
            }
            e.put("text", text.toString());
            timeline.add(e);
        }

        for (AssetBorrow b : borrowMapper.selectByAsset(id)) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("time", fmtTime(b.getBorrowTime()));
            e.put("type", "借用");
            e.put("cls", "warning");
            e.put("text", "被借出" + (b.getPurpose() == null || b.getPurpose().isBlank() ? "" : " · " + b.getPurpose()));
            timeline.add(e);
            if (b.getActualReturn() != null) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("time", fmtTime(b.getActualReturn()));
                r.put("type", "归还");
                r.put("cls", "success");
                r.put("text", "归还入库，恢复在用");
                timeline.add(r);
            }
        }
        for (AssetRepair r : repairMapper.selectByAsset(id)) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("time", fmtTime(r.getRepairDate()));
            e.put("type", "维修");
            e.put("cls", "danger");
            e.put("text", "报修：" + r.getFaultDesc() + ("1".equals(r.getStatus()) ? "（已修复" + (r.getResult() == null || r.getResult().isBlank() ? "" : "：" + r.getResult()) + "）" : "（维修中）"));
            timeline.add(e);
        }
        for (AssetScrap sc : scrapMapper.selectByAsset(id)) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("time", fmtTime(sc.getApplyTime()));
            e.put("type", "报废");
            e.put("cls", sc.getStatus().equals("1") ? "info" : "warning");
            e.put("text", "报废申请：" + sc.getScrapReason() + ("1".equals(sc.getStatus()) ? "（已批准）" : "（待审批）"));
            timeline.add(e);
        }
        timeline.sort((a, b) -> String.valueOf(b.get("time")).compareTo(String.valueOf(a.get("time"))));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("asset", asset);
        out.put("timeline", timeline);
        return Result.ok(out);
    }

    /**
     * 公开扫码接口的返回体：字段白名单 = 标签展示所需（编号、名称、分类、状态、位置、保管人姓名）。
     * 用独立类型而不是 {@link AssetInfo}，避免日后给实体加字段时又从这里漏出去。
     */
    public record AssetLabel(String assetCode, String assetName, String category,
                             String status, String location, String custodianName) {
    }

    /** 资产标签公开查询（拦截器放行，仅返回标签展示所需字段） */
    @GetMapping("/code/{code}")
    public Result<AssetLabel> byCode(@PathVariable String code) {
        AssetInfo asset = assetInfoMapper.selectLabelByCode(code);
        if (asset == null) {
            throw new BizException(404, "资产不存在: " + code);
        }
        return Result.ok(new AssetLabel(asset.getAssetCode(), asset.getAssetName(), asset.getCategory(),
                asset.getStatus(), asset.getLocation(), asset.getCustodianName()));
    }

    @PostMapping
    @RequirePerm("asset:info:add")
    public Result<Void> add(@RequestBody AssetInfo asset, HttpServletRequest request) {
        String code = Validate.required(asset.getAssetCode(), "资产编号");
        Validate.maxLength(code, 30, "资产编号");
        String name = Validate.required(asset.getAssetName(), "资产名称");
        Validate.maxLength(name, 100, "资产名称");
        Validate.required(asset.getCategory(), "资产分类");
        Validate.maxLength(asset.getCategory(), 30, "资产分类");
        Validate.range(asset.getPurchasePrice(), BigDecimal.ZERO, new BigDecimal("99999999"), "购置价格");
        Validate.range(asset.getUsefulLife(), 1, 240, "使用年限（月）");
        Validate.oneOf(asset.getDepreciationMethod(), Set.of("1", "2"), "折旧方法");
        if (assetInfoMapper.selectByCode(code) != null) {
            throw new BizException(ErrorCode.DUPLICATE, "资产编号已存在: " + code);
        }
        asset.setAssetCode(code);
        asset.setAssetName(name);
        asset.setCreateBy((String) request.getAttribute("username"));
        // 新增统一走 Service：状态默认值 + 折旧计算在事务内完成
        flowService.registerAsset(asset, asset.getCreateBy());
        return Result.ok();
    }

    /**
     * 编辑资产：与库内现值合并后整体回写，并在同一事务内重算折旧（H2）——
     * 修改原值/使用年限/折旧方法后，月折旧额与净值必须同步更新，不许残留旧值。
     */
    @PutMapping
    @RequirePerm("asset:info:edit")
    public Result<Void> edit(@RequestBody AssetInfo patch, HttpServletRequest request) {
        if (patch.getAssetId() == null) {
            throw new BizException(ErrorCode.PARAM_ID_MISSING, "缺少资产 ID");
        }
        Validate.maxLength(patch.getAssetName(), 100, "资产名称");
        Validate.maxLength(patch.getCategory(), 30, "资产分类");
        Validate.range(patch.getPurchasePrice(), BigDecimal.ZERO, new BigDecimal("99999999"), "购置价格");
        Validate.range(patch.getUsefulLife(), 1, 240, "使用年限（月）");
        Validate.oneOf(patch.getDepreciationMethod(), Set.of("1", "2"), "折旧方法");
        String operator = (String) request.getAttribute("username");
        flowService.updateAsset(patch, operator);
        return Result.ok();
    }

    /** 调拨：变更部门/存放位置，写调拨记录进时间线 */
    @PostMapping("/{id}/transfer")
    @RequirePerm("asset:info:edit")
    public Result<Void> transfer(@PathVariable Long id, @RequestBody Map<String, Object> body,
                                 HttpServletRequest request) {
        Long toDept = body.get("departmentId") == null ? null : Long.valueOf(String.valueOf(body.get("departmentId")));
        String toLocation = body.get("location") == null ? null : String.valueOf(body.get("location"));
        String reason = body.get("reason") == null ? "" : String.valueOf(body.get("reason"));
        flowService.transferAsset(id, toDept, toLocation, reason, (String) request.getAttribute("username"));
        return Result.ok();
    }

    @DeleteMapping("/{ids}")
    @RequirePerm("asset:info:remove")
    public Result<Void> remove(@PathVariable String ids) {
        List<Long> idList = Arrays.stream(ids.split(",")).map(Long::valueOf).toList();
        flowService.removeAssets(idList);
        return Result.ok();
    }
}
