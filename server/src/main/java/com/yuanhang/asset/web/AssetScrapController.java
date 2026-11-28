package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.AssetScrap;
import com.yuanhang.asset.asset.mapper.AssetScrapMapper;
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
import java.time.LocalDateTime;

@RestController
@RequestMapping("/asset/scrap")
public class AssetScrapController {

    private final AssetScrapMapper scrapMapper;
    private final AssetFlowService flowService;

    public AssetScrapController(AssetScrapMapper scrapMapper, AssetFlowService flowService) {
        this.scrapMapper = scrapMapper;
        this.flowService = flowService;
    }

    @GetMapping("/list")
    @RequirePerm("asset:scrap:list")
    public Result<TableData<AssetScrap>> list(@RequestParam(defaultValue = "") String keyword,
                                              @RequestParam(defaultValue = "") String status,
                                              @RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "10") int size) {
        int offset = (page - 1) * size;
        List<AssetScrap> records = scrapMapper.selectPage(keyword, status, offset, size);
        return Result.ok(TableData.of(records, scrapMapper.countPage(keyword, status)));
    }

    /** 提交报废申请（不变更资产状态，审批通过时才流转） */
    @PostMapping
    @RequirePerm("asset:scrap:add")
    public Result<Void> add(@RequestBody AssetScrap scrap, HttpServletRequest request) {
        Validate.required(scrap.getAssetId(), "报废资产");
        String reason = Validate.required(scrap.getScrapReason(), "报废原因");
        Validate.maxLength(reason, 500, "报废原因");
        Validate.range(scrap.getScrapValue(), BigDecimal.ZERO,
                new BigDecimal("99999999"), "残值");
        scrap.setScrapReason(reason);
        scrap.setStatus("0");
        scrap.setApplyTime(LocalDateTime.now());
        scrap.setCreateBy((String) request.getAttribute("username"));
        scrapMapper.insert(scrap);
        return Result.ok();
    }

    /** 审批通过：状态机校验（仅【在用】可批准报废）+ 资产流转（事务） */
    @PutMapping("/{id}/approve")
    @RequirePerm("asset:scrap:approve")
    public Result<Void> approve(@PathVariable Long id, HttpServletRequest request) {
        flowService.approveScrap(id, ((Number) request.getAttribute("uid")).longValue());
        return Result.ok();
    }

    @DeleteMapping("/{ids}")
    @RequirePerm("asset:scrap:remove")
    public Result<Void> remove(@PathVariable String ids) {
        List<Long> idList = Arrays.stream(ids.split(",")).map(Long::valueOf).toList();
        scrapMapper.deleteByIds(idList);
        return Result.ok();
    }
}
