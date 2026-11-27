package com.yuanhang.asset;

import com.yuanhang.asset.asset.entity.AssetBorrow;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.AssetRepair;
import com.yuanhang.asset.asset.entity.AssetScrap;
import com.yuanhang.asset.asset.mapper.AssetBorrowMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.mapper.AssetRepairMapper;
import com.yuanhang.asset.asset.mapper.AssetScrapMapper;
import com.yuanhang.asset.asset.mapper.AssetTransferMapper;
import com.yuanhang.asset.asset.service.AssetFlowService;
import com.yuanhang.asset.asset.service.DepreService;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 状态机单测：覆盖状态机核心逻辑。
 * 不变量：0 在用 / 1 借出 / 2 维修中 / 3 已报废；非法状态操作必须给出可读拒绝。
 */
class AssetFlowServiceTest {

    private AssetInfoMapper assetInfoMapper;
    private AssetBorrowMapper borrowMapper;
    private AssetRepairMapper repairMapper;
    private AssetScrapMapper scrapMapper;
    private AssetTransferMapper transferMapper;
    private AssetFlowService service;

    @BeforeEach
    void setUp() {
        assetInfoMapper = Mockito.mock(AssetInfoMapper.class);
        borrowMapper = Mockito.mock(AssetBorrowMapper.class);
        repairMapper = Mockito.mock(AssetRepairMapper.class);
        scrapMapper = Mockito.mock(AssetScrapMapper.class);
        transferMapper = Mockito.mock(AssetTransferMapper.class);
        service = new AssetFlowService(assetInfoMapper, borrowMapper, repairMapper,
                scrapMapper, transferMapper, new DepreService());
    }

    private AssetInfo asset(String status) {
        AssetInfo a = new AssetInfo();
        a.setAssetId(1L);
        a.setAssetCode("ZC-TEST-001");
        a.setAssetName("测试资产");
        a.setStatus(status);
        a.setPurchasePrice(new BigDecimal("12000"));
        a.setUsefulLife(60);
        a.setDepreciationMethod("1");
        a.setPurchaseDate(LocalDate.now().minusMonths(6));
        return a;
    }

    @Test
    void 在用资产可借出且状态置借出() {
        when(assetInfoMapper.selectById(1L)).thenReturn(asset("0"));
        when(assetInfoMapper.updateStatusIf(1L, "1", "0")).thenReturn(1);
        AssetBorrow b = new AssetBorrow();
        b.setAssetId(1L);
        service.registerBorrow(b, "tester");
        verify(borrowMapper).insert(any(AssetBorrow.class));
        // 状态变更走条件更新（expected=0），不再是无条件 UPDATE
        verify(assetInfoMapper).updateStatusIf(1L, "1", "0");
    }

    /**
     * 并发借出回归：两个请求都读到 status='0'（都能通过前置校验），
     * 但只有第一个请求的条件更新命中 1 行；第二个命中 0 行，必须被拒。
     * 这里用两次连续调用模拟竞争（等价于两个线程依次抢锁）。
     */
    @Test
    void 并发借出_后到请求条件更新0行_被拒且只落一条在借单() {
        // 两次前置 selectById 都看到「在用」，CAS 失败后复查看到「借出」
        when(assetInfoMapper.selectById(1L))
                .thenReturn(asset("0"), asset("0"), asset("1"));
        when(assetInfoMapper.updateStatusIf(1L, "1", "0")).thenReturn(1, 0);

        AssetBorrow first = new AssetBorrow();
        first.setAssetId(1L);
        service.registerBorrow(first, "tester");

        AssetBorrow second = new AssetBorrow();
        second.setAssetId(1L);
        BizException e = assertThrows(BizException.class, () -> service.registerBorrow(second, "tester"));
        assertEquals(ErrorCode.STATE_CONFLICT, e.getCode());
        assertTrue(e.getMessage().contains("借出"));

        verify(borrowMapper, times(1)).insert(any(AssetBorrow.class));
    }

    @Test
    void 借出中的资产再借被拒且报文含当前状态() {
        when(assetInfoMapper.selectById(1L)).thenReturn(asset("1"));
        AssetBorrow b = new AssetBorrow();
        b.setAssetId(1L);
        BizException e = assertThrows(BizException.class, () -> service.registerBorrow(b, "tester"));
        assertTrue(e.getMessage().contains("借出"));
        assertTrue(e.getMessage().contains("测试资产"));
        verify(borrowMapper, never()).insert(any(AssetBorrow.class));
    }

    @Test
    void 维修完成复位在用且时长与保养日期落库() {
        AssetRepair repair = new AssetRepair();
        repair.setRepairId(9L);
        repair.setAssetId(1L);
        repair.setStatus("0");
        repair.setCreateTime(LocalDateTime.now().minusHours(3));
        repair.setDispatchTime(LocalDateTime.now().minusHours(2));
        when(repairMapper.selectById(9L)).thenReturn(repair);
        when(assetInfoMapper.selectById(1L)).thenReturn(asset("2"));

        service.completeRepair(9L, "更换风扇", "2026-12-31");

        // 响应时长 = 报修→派工 约 1h；维修时长 = 派工→完工 约 2h；均为非负
        verify(repairMapper).setCompleted(eq(9L), eq("更换风扇"), eq("2026-12-31"), any(), any());
        verify(assetInfoMapper).updateStatus(1L, "0");
    }

    @Test
    void 借出中的资产不可调拨() {
        when(assetInfoMapper.selectById(1L)).thenReturn(asset("1"));
        BizException e = assertThrows(BizException.class,
                () -> service.transferAsset(1L, 2L, "新位置", "原因", "tester"));
        assertTrue(e.getMessage().contains("借出"));
        verify(transferMapper, never()).insert(any());
    }

    @Test
    void 借用中的资产不可删除_在用资产可删() {
        when(assetInfoMapper.selectById(1L)).thenReturn(asset("1"));
        assertThrows(BizException.class, () -> service.removeAssets(List.of(1L)));
        verify(assetInfoMapper, never()).deleteByIds(any());

        when(assetInfoMapper.selectById(2L)).thenReturn(asset("0"));
        when(scrapMapper.countPendingByAsset(2L)).thenReturn(0L);
        service.removeAssets(List.of(2L));
        verify(assetInfoMapper).deleteByIds(List.of(2L));
    }

    @Test
    void 有待审批报废的资产不可删除() {
        when(assetInfoMapper.selectById(1L)).thenReturn(asset("0"));
        when(scrapMapper.countPendingByAsset(1L)).thenReturn(1L);
        assertThrows(BizException.class, () -> service.removeAssets(List.of(1L)));
        verify(assetInfoMapper, never()).deleteByIds(any());
    }

    @Test
    void 报废审批通过后资产置已报废() {
        AssetScrap scrap = new AssetScrap();
        scrap.setScrapId(5L);
        scrap.setAssetId(1L);
        scrap.setStatus("0");
        when(scrapMapper.selectById(5L)).thenReturn(scrap);
        when(assetInfoMapper.selectById(1L)).thenReturn(asset("0"));

        service.approveScrap(5L, 1L);

        verify(scrapMapper).setApproved(eq(5L), eq(1L));
        verify(assetInfoMapper).updateStatus(1L, "3");
    }

    @Test
    void 已报废资产的报废不可重复审批() {
        AssetScrap scrap = new AssetScrap();
        scrap.setScrapId(5L);
        scrap.setAssetId(1L);
        scrap.setStatus("1");
        when(scrapMapper.selectById(5L)).thenReturn(scrap);
        assertThrows(BizException.class, () -> service.approveScrap(5L, 1L));
        verify(assetInfoMapper, never()).updateStatus(any(), any());
    }
}
