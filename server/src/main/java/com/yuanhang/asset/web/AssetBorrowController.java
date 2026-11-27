package com.yuanhang.asset.web;

import com.yuanhang.asset.asset.entity.AssetBorrow;
import com.yuanhang.asset.asset.mapper.AssetBorrowMapper;
import com.yuanhang.asset.asset.service.AssetFlowService;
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

@RestController
@RequestMapping("/asset/borrow")
public class AssetBorrowController {

    private final AssetBorrowMapper borrowMapper;
    private final AssetFlowService flowService;

    public AssetBorrowController(AssetBorrowMapper borrowMapper, AssetFlowService flowService) {
        this.borrowMapper = borrowMapper;
        this.flowService = flowService;
    }

    @GetMapping("/list")
    @RequirePerm("asset:borrow:list")
    public Result<TableData<AssetBorrow>> list(@RequestParam(defaultValue = "") String keyword,
                                               @RequestParam(defaultValue = "") String status,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "10") int size) {
        int offset = (page - 1) * size;
        List<AssetBorrow> records = borrowMapper.selectPage(keyword, status, offset, size);
        return Result.ok(TableData.of(records, borrowMapper.countPage(keyword, status)));
    }

    /** 登记借用：状态机校验（仅【在用】可借）+ 事务内联动资产状态 */
    @PostMapping
    @RequirePerm("asset:borrow:add")
    public Result<Void> add(@RequestBody AssetBorrow borrow, HttpServletRequest request) {
        Validate.required(borrow.getAssetId(), "借用资产");
        Validate.required(borrow.getUserId(), "借用人");
        Validate.maxLength(borrow.getPurpose(), 500, "借用用途");
        flowService.registerBorrow(borrow, (String) request.getAttribute("username"));
        return Result.ok();
    }

    /** 归还：事务内记录归还时间并恢复资产状态 */
    @PutMapping("/{id}/return")
    @RequirePerm("asset:borrow:return")
    public Result<Void> giveBack(@PathVariable Long id) {
        flowService.giveBack(id);
        return Result.ok();
    }

    @DeleteMapping("/{ids}")
    @RequirePerm("asset:borrow:remove")
    public Result<Void> remove(@PathVariable String ids) {
        List<Long> idList = Arrays.stream(ids.split(",")).map(Long::valueOf).toList();
        flowService.removeBorrows(idList);
        return Result.ok();
    }
}
