package com.yuanhang.asset.asset.service;

import com.yuanhang.asset.asset.entity.AssetBorrow;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.AssetRepair;
import com.yuanhang.asset.asset.entity.AssetScrap;
import com.yuanhang.asset.asset.mapper.AssetBorrowMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.mapper.AssetRepairMapper;
import com.yuanhang.asset.asset.mapper.AssetScrapMapper;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 资产流转业务：借用 / 归还 / 报修 / 完工 / 报废申请 / 审批。
 * 每次流转前置校验资产当前状态（状态机约束），多表写操作在事务内完成。
 * 资产状态不变量：0 在用 / 1 借出 / 2 维修中 / 3 已报废。
 */
@Service
public class AssetFlowService {

    private static final Map<String, String> STATUS_TEXT = Map.of(
            "0", "在用", "1", "借出", "2", "维修中", "3", "已报废"
    );

    private final AssetInfoMapper assetInfoMapper;
    private final AssetBorrowMapper borrowMapper;
    private final AssetRepairMapper repairMapper;
    private final AssetScrapMapper scrapMapper;
    private final com.yuanhang.asset.asset.mapper.AssetTransferMapper transferMapper;
    private final DepreService depreService;

    public AssetFlowService(AssetInfoMapper assetInfoMapper, AssetBorrowMapper borrowMapper,
                            AssetRepairMapper repairMapper, AssetScrapMapper scrapMapper,
                            com.yuanhang.asset.asset.mapper.AssetTransferMapper transferMapper,
                            DepreService depreService) {
        this.assetInfoMapper = assetInfoMapper;
        this.borrowMapper = borrowMapper;
        this.repairMapper = repairMapper;
        this.scrapMapper = scrapMapper;
        this.transferMapper = transferMapper;
        this.depreService = depreService;
    }

    private AssetInfo mustGetAsset(Long assetId) {
        AssetInfo asset = assetInfoMapper.selectById(assetId);
        if (asset == null) {
            throw new BizException(400, "资产不存在");
        }
        return asset;
    }

    private static java.math.BigDecimal hoursBetween(java.time.LocalDateTime from, java.time.LocalDateTime to) {
        double h = Math.max(0, java.time.Duration.between(from, to).toMinutes()) / 60.0;
        return java.math.BigDecimal.valueOf(h).setScale(1, java.math.RoundingMode.HALF_UP);
    }

    /** 折旧重算：以库内现值为基准重算月折旧额与净值（编辑/调拨后必须保持一致，H2）。
     *  0 原值（占位资产）直接记 0 折旧，不进入计算器（计算器要求原值 > 0）。 */
    private void recalcDepre(AssetInfo asset) {
        if (asset.getPurchasePrice() == null || asset.getPurchasePrice().signum() <= 0
                || asset.getUsefulLife() == null || asset.getUsefulLife() <= 0) {
            asset.setMonthlyDepre(java.math.BigDecimal.ZERO);
            asset.setNetValue(asset.getPurchasePrice() == null ? java.math.BigDecimal.ZERO : asset.getPurchasePrice());
            return;
        }
        Map<String, Object> d = depreService.compute(
                asset.getPurchasePrice(), asset.getUsefulLife(),
                asset.getDepreciationMethod(), asset.getPurchaseDate());
        asset.setMonthlyDepre((java.math.BigDecimal) d.get("monthlyDepre"));
        asset.setNetValue((java.math.BigDecimal) d.get("netValue"));
    }

    /** 新增登记：入库前统一计算折旧 */
    @Transactional
    public void registerAsset(AssetInfo asset, String operator) {
        if (asset.getDepreciationMethod() == null) {
            asset.setDepreciationMethod(DepreService.METHOD_STRAIGHT);
        }
        if (asset.getStatus() == null) {
            asset.setStatus("0");
        }
        recalcDepre(asset);
        asset.setCreateBy(operator);
        assetInfoMapper.insert(asset);
    }

    /** 编辑：与库内现值合并（patch 语义），同一事务内重算折旧并整体回写。
     *  status 只能经流转端点（借用/维修/报废审批）变更，PUT 直改一律剥离。 */
    @Transactional
    public void updateAsset(AssetInfo patch, String operator) {
        patch.setStatus(null);
        AssetInfo merged = mustGetAsset(patch.getAssetId());
        if (patch.getAssetName() != null) merged.setAssetName(patch.getAssetName());
        if (patch.getCategory() != null) merged.setCategory(patch.getCategory());
        if (patch.getModel() != null) merged.setModel(patch.getModel());
        if (patch.getSpecs() != null) merged.setSpecs(patch.getSpecs());
        if (patch.getPurchaseDate() != null) merged.setPurchaseDate(patch.getPurchaseDate());
        if (patch.getPurchasePrice() != null) merged.setPurchasePrice(patch.getPurchasePrice());
        if (patch.getUsefulLife() != null) merged.setUsefulLife(patch.getUsefulLife());
        if (patch.getDepreciationMethod() != null) merged.setDepreciationMethod(patch.getDepreciationMethod());
        if (patch.getDepartmentId() != null) merged.setDepartmentId(patch.getDepartmentId());
        if (patch.getCustodianId() != null) merged.setCustodianId(patch.getCustodianId());
        if (patch.getLocation() != null) merged.setLocation(patch.getLocation());
        if (patch.getStatus() != null) merged.setStatus(patch.getStatus());
        if (patch.getRemark() != null) merged.setRemark(patch.getRemark());
        merged.setUpdateBy(operator);
        recalcDepre(merged);
        assetInfoMapper.update(merged);
    }

    private void requireStatus(AssetInfo asset, String expected, String action) {
        if (!expected.equals(asset.getStatus())) {
            throw new BizException(400,
                    "操作失败：资产「" + asset.getAssetName() + "」当前为【"
                            + STATUS_TEXT.get(asset.getStatus()) + "】，仅【"
                            + STATUS_TEXT.get(expected) + "】状态可" + action);
        }
    }

    /**
     * 借出：状态机前置校验 + 条件更新（CAS）锁定资产，落锁成功后才插借用单。
     *
     * <p>并发下两个请求都会通过 {@code status='0'} 的前置校验，真正决胜的是条件更新：
     * 数据库行锁保证只有一个事务能把 0 改成 1，后到者影响行数为 0。此处必须抛业务异常拒绝，
     * 否则两个请求各插一条借用记录，同一资产就有两条在借单。
     */
    @Transactional
    public void registerBorrow(AssetBorrow borrow, String operator) {
        AssetInfo asset = mustGetAsset(borrow.getAssetId());
        requireStatus(asset, "0", "借用");
        // 先条件更新拿锁（在插单之前），影响行数为 0 说明状态已被并发请求抢走
        int affected = assetInfoMapper.updateStatusIf(asset.getAssetId(), "1", "0");
        if (affected == 0) {
            AssetInfo latest = assetInfoMapper.selectById(asset.getAssetId());
            String latestText = latest == null ? "已删除"
                    : STATUS_TEXT.getOrDefault(String.valueOf(latest.getStatus()), String.valueOf(latest.getStatus()));
            throw new BizException(ErrorCode.STATE_CONFLICT,
                    "借用失败：资产「" + asset.getAssetName() + "」当前为【" + latestText
                            + "】，已被其他操作抢先借出或变更，仅【在用】状态可借用，请刷新后重试");
        }
        borrow.setBorrowTime(LocalDateTime.now());
        borrow.setStatus("0");
        borrow.setCreateBy(operator);
        borrowMapper.insert(borrow);
    }

    @Transactional
    public void giveBack(Long borrowId) {
        AssetBorrow borrow = borrowMapper.selectById(borrowId);
        if (borrow == null) {
            throw new BizException(404, "借用记录不存在");
        }
        if (!"0".equals(borrow.getStatus())) {
            throw new BizException(400, "该记录已归还");
        }
        borrowMapper.setReturned(borrowId);
        assetInfoMapper.updateStatus(borrow.getAssetId(), "0");
    }

    @Transactional
    public void removeBorrows(java.util.List<Long> ids) {
        for (Long id : ids) {
            AssetBorrow borrow = borrowMapper.selectById(id);
            if (borrow == null) {
                continue;
            }
            if ("0".equals(borrow.getStatus())) {
                // 状态机约束下同一资产至多一条在借记录，删除即复位
                assetInfoMapper.updateStatus(borrow.getAssetId(), "0");
            }
            borrowMapper.deleteByIds(java.util.List.of(id));
        }
    }

    /** 删除维修记录：未完结的记录删除后资产必须复位在用（与借用删除同规） */
    /** 删除资产守卫——借用中/维修中/待审批报废的资产必须先走完流程 */
    @Transactional
    public void removeAssets(java.util.List<Long> ids) {
        for (Long id : ids) {
            AssetInfo asset = mustGetAsset(id);
            if ("1".equals(asset.getStatus()) || "2".equals(asset.getStatus())) {
                throw new BizException(400, "资产「" + asset.getAssetName()
                        + "」当前为【" + STATUS_TEXT.get(asset.getStatus()) + "】，请先完成归还或维修完结再删除");
            }
            if (scrapMapper.countPendingByAsset(id) > 0) {
                throw new BizException(400, "资产「" + asset.getAssetName() + "」有待审批的报废申请，请先审批再删除");
            }
        }
        assetInfoMapper.deleteByIds(ids);
    }

    @Transactional
    public void removeRepairs(java.util.List<Long> ids) {
        for (Long id : ids) {
            AssetRepair repair = repairMapper.selectById(id);
            if (repair == null) {
                continue;
            }
            if ("0".equals(repair.getStatus())) {
                assetInfoMapper.updateStatus(repair.getAssetId(), "0");
            }
            repairMapper.deleteByIds(java.util.List.of(id));
        }
    }

    @Transactional
    public void reportRepair(AssetRepair repair, String operator) {
        AssetInfo asset = mustGetAsset(repair.getAssetId());
        requireStatus(asset, "0", "报修");
        if (repair.getFaultLevel() == null || repair.getFaultLevel().isBlank()) {
            repair.setFaultLevel("1");
        }
        repair.setStatus("0");
        repair.setCreateBy(operator);
        repairMapper.insert(repair);
        assetInfoMapper.updateStatus(asset.getAssetId(), "2");
    }

    /** N3 派工：登记维修方并起算响应时长 */
    @Transactional
    public void dispatchRepair(Long repairId, AssetRepair body) {
        AssetRepair repair = repairMapper.selectById(repairId);
        if (repair == null) {
            throw new BizException(404, "维修记录不存在");
        }
        if (!"0".equals(repair.getStatus())) {
            throw new BizException(400, "该维修已完结，不能再派工");
        }
        if (body.getRepairPerson() == null || body.getRepairPerson().isBlank()) {
            throw new BizException(400, "维修人员不能为空");
        }
        repair.setRepairPerson(body.getRepairPerson().trim());
        repair.setRepairCompany(body.getRepairCompany());
        repairMapper.setDispatched(repair);
    }

    /** 维修完成：结果与保养日期落库 + 时长自动计算 + 资产恢复在用（事务） */
    @Transactional
    public void completeRepair(Long repairId, String result, String nextMaintenance) {
        AssetRepair repair = repairMapper.selectById(repairId);
        if (repair == null) {
            throw new BizException(404, "维修记录不存在");
        }
        if (!"0".equals(repair.getStatus())) {
            throw new BizException(400, "该维修已完结");
        }
        String finalResult = (result == null || result.isBlank()) ? "已修复" : result.trim();

        // N3 时长自动计算：响应 = 报修→派工（未派工按报修时间起算），维修 = 派工→完工
        // 种子/历史行的 create_time 可能为空，全部做空值防御
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime createTime = repair.getCreateTime();
        LocalDateTime dispatch = repair.getDispatchTime();
        java.math.BigDecimal response = (createTime != null && dispatch != null)
                ? hoursBetween(createTime, dispatch) : java.math.BigDecimal.ZERO;
        LocalDateTime base = dispatch != null ? dispatch : createTime;
        java.math.BigDecimal repairHours = base == null ? java.math.BigDecimal.ZERO : hoursBetween(base, now);

        repairMapper.setCompleted(repairId, finalResult, nextMaintenance, response, repairHours);
        assetInfoMapper.updateStatus(repair.getAssetId(), "0");
    }

    /** G5 调拨：部门/位置变更 + 调拨记录落表（时间线事件源），事务 */
    @Transactional
    public void transferAsset(Long assetId, Long toDeptId, String toLocation, String reason, String operator) {
        AssetInfo asset = mustGetAsset(assetId);
        requireStatus(asset, "0", "调拨"); // 借出/维修中/已报废均不可调拨
        if ((toDeptId == null) && (toLocation == null || toLocation.isBlank())) {
            throw new BizException(400, "调拨目标（部门/位置）至少填一项");
        }
        com.yuanhang.asset.asset.entity.AssetTransfer t = new com.yuanhang.asset.asset.entity.AssetTransfer();
        t.setAssetId(assetId);
        t.setFromDept(asset.getDepartmentId());
        t.setToDept(toDeptId);
        t.setFromLocation(asset.getLocation());
        t.setToLocation(toLocation);
        t.setReason(reason);
        t.setOperator(operator);
        transferMapper.insert(t);

        AssetInfo patch = new AssetInfo();
        patch.setAssetId(assetId);
        if (toDeptId != null) {
            patch.setDepartmentId(toDeptId);
        }
        if (toLocation != null) {
            patch.setLocation(toLocation);
        }
        patch.setUpdateBy(operator);
        assetInfoMapper.update(patch);
    }

    @Transactional
    public void approveScrap(Long scrapId, Long approverId) {
        AssetScrap scrap = scrapMapper.selectById(scrapId);
        if (scrap == null) {
            throw new BizException(404, "报废申请不存在");
        }
        if (!"0".equals(scrap.getStatus())) {
            throw new BizException(400, "该申请已审批");
        }
        AssetInfo asset = mustGetAsset(scrap.getAssetId());
        requireStatus(asset, "0", "批准报废");
        scrapMapper.setApproved(scrapId, approverId);
        assetInfoMapper.updateStatus(scrap.getAssetId(), "3");
    }
}
