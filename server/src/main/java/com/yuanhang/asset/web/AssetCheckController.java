package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.AssetCheck;
import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import com.yuanhang.asset.asset.mapper.AssetCheckDetailMapper;
import com.yuanhang.asset.asset.mapper.AssetCheckMapper;
import com.yuanhang.asset.asset.service.AssetCheckService;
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

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/asset/check")
public class AssetCheckController {

    private final AssetCheckMapper checkMapper;
    private final AssetCheckDetailMapper detailMapper;
    private final AssetCheckService checkService;

    public AssetCheckController(AssetCheckMapper checkMapper, AssetCheckDetailMapper detailMapper,
                                AssetCheckService checkService) {
        this.checkMapper = checkMapper;
        this.detailMapper = detailMapper;
        this.checkService = checkService;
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
        checkService.remove(idList);
        return Result.ok();
    }

    /** 生成盘点明细：范围 = 未报废 + 可选部门/分类过滤，默认账实相符 */
    @PostMapping("/{id}/generate")
    @RequirePerm("asset:check:edit")
    public Result<Map<String, Object>> generate(@PathVariable Long id) {
        return Result.ok(checkService.generate(id));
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
        Validate.oneOf(actual, Set.of("正常", "在用", "借出", "维修中", "缺失", "毁损"), "实盘状态");
        detail.setActualStatus(actual);
        detail.setResult(CheckRules.judge(detail.getExpectedStatus(), actual));
        detail.setRemark(body.getRemark());
        detailMapper.updateActual(detail);
        return Result.ok();
    }

    /**
     * 录入盘点范围外资产（盘盈候选）：实盘发现、台账中没有的编号。
     * 结算时由 {@link AssetCheckService#finish(Long)} 补建台账并计入 surplusCount。
     */
    @PostMapping("/detail")
    @RequirePerm("asset:check:edit")
    public Result<AssetCheckDetail> addSurplusDetail(@RequestBody AssetCheckDetail body) {
        if (body.getCheckId() == null) {
            throw new BizException(ErrorCode.PARAM_ID_MISSING, "缺少盘点单 ID");
        }
        Validate.maxLength(body.getRemark(), 500, "备注");
        return Result.ok(checkService.addSurplusDetail(body.getCheckId(), body.getAssetId(), body.getRemark()));
    }

    /** 完成盘点：按明细汇总差异并关闭盘点单（四类计数之和 == 明细总数，且范围必须全覆盖） */
    @PutMapping("/{id}/finish")
    @RequirePerm("asset:check:edit")
    public Result<AssetCheck> finish(@PathVariable Long id) {
        return Result.ok(checkService.finish(id));
    }

    private AssetCheck mustGet(Long id) {
        AssetCheck check = checkMapper.selectById(id);
        if (check == null) {
            throw new BizException(404, "盘点单不存在");
        }
        return check;
    }
}
