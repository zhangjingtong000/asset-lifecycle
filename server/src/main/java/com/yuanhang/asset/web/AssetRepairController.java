package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.AssetRepair;
import com.yuanhang.asset.asset.mapper.AssetRepairMapper;
import com.yuanhang.asset.asset.service.AssetFlowService;
import com.yuanhang.asset.common.BizException;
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

import java.util.Arrays;
import java.util.List;
import java.math.BigDecimal;
import java.util.Set;

@RestController
@RequestMapping("/asset/repair")
public class AssetRepairController {

    private final AssetRepairMapper repairMapper;
    private final AssetFlowService flowService;

    public AssetRepairController(AssetRepairMapper repairMapper, AssetFlowService flowService) {
        this.repairMapper = repairMapper;
        this.flowService = flowService;
    }

    @GetMapping("/list")
    @RequirePerm("asset:repair:list")
    public Result<TableData<AssetRepair>> list(@RequestParam(defaultValue = "") String keyword,
                                               @RequestParam(defaultValue = "") String status,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "10") int size) {
        int offset = (page - 1) * size;
        List<AssetRepair> records = repairMapper.selectPage(keyword, status, offset, size);
        return Result.ok(TableData.of(records, repairMapper.countPage(keyword, status)));
    }

    /** 登记报修：状态机校验（仅【在用】可报修） */
    @PostMapping
    @RequirePerm("asset:repair:add")
    public Result<Void> add(@RequestBody AssetRepair repair, HttpServletRequest request) {
        Validate.required(repair.getAssetId(), "报修资产");
        String faultDesc = Validate.required(repair.getFaultDesc(), "故障描述");
        Validate.maxLength(faultDesc, 500, "故障描述");
        Validate.oneOf(repair.getFaultLevel(), Set.of("1", "2", "3"), "故障等级");
        Validate.range(repair.getCost(), BigDecimal.ZERO, new BigDecimal("9999999"), "预估费用");
        repair.setFaultDesc(faultDesc);
        flowService.reportRepair(repair, (String) request.getAttribute("username"));
        return Result.ok();
    }

    /** 派工：登记维修方，起算响应时长 */
    @PostMapping("/{id}/dispatch")
    @RequirePerm("asset:repair:edit")
    public Result<Void> dispatch(@PathVariable Long id, @RequestBody AssetRepair body) {
        Validate.required(body.getRepairPerson(), "维修人员");
        Validate.maxLength(body.getRepairPerson(), 64, "维修人员");
        flowService.dispatchRepair(id, body);
        return Result.ok();
    }

    /** 维修完成：结果落库 + 时长自动计算 + 保养日期 + 资产恢复在用（事务） */
    @PutMapping("/{id}/complete")
    @RequirePerm("asset:repair:complete")
    public Result<Void> complete(@PathVariable Long id, @RequestBody AssetRepair body) {
        Validate.maxLength(body.getResult(), 500, "维修结果");
        flowService.completeRepair(id, body.getResult(),
                body.getNextMaintenance() == null ? null : body.getNextMaintenance().toString());
        return Result.ok();
    }

    @DeleteMapping("/{ids}")
    @RequirePerm("asset:repair:remove")
    public Result<Void> remove(@PathVariable String ids) {
        List<Long> idList = Arrays.stream(ids.split(",")).map(Long::valueOf).toList();
        flowService.removeRepairs(idList);
        return Result.ok();
    }
}
