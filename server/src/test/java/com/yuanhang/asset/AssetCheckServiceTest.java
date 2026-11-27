package com.yuanhang.asset;

import com.yuanhang.asset.asset.entity.AssetCheck;
import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.mapper.AssetCheckDetailMapper;
import com.yuanhang.asset.asset.mapper.AssetCheckMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.service.AssetCheckService;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 盘点结算的覆盖率与盘盈分支（缺陷修复回归）。
 *
 * <p>两条不变量：
 * <ul>
 *   <li>范围资产未全部出现在明细 → 拒绝结算，不写盘点单、不回写资产；</li>
 *   <li>明细出现台账中不存在的资产（账外资产）→ 计入 surplus_count，而不是静默丢弃。</li>
 * </ul>
 */
class AssetCheckServiceTest {

    private AssetCheckMapper checkMapper;
    private AssetCheckDetailMapper detailMapper;
    private AssetInfoMapper assetInfoMapper;
    private AssetCheckService service;

    @BeforeEach
    void setUp() {
        checkMapper = Mockito.mock(AssetCheckMapper.class);
        detailMapper = Mockito.mock(AssetCheckDetailMapper.class);
        assetInfoMapper = Mockito.mock(AssetInfoMapper.class);
        service = new AssetCheckService(checkMapper, detailMapper, assetInfoMapper);
    }

    private AssetCheck check(String status) {
        AssetCheck c = new AssetCheck();
        c.setCheckId(7L);
        c.setCheckName("2026 年中盘点");
        c.setCheckTime(LocalDate.of(2026, 6, 30));
        c.setStatus(status);
        return c;
    }

    private AssetCheckDetail detail(Long assetId, String result) {
        AssetCheckDetail d = new AssetCheckDetail();
        d.setCheckId(7L);
        d.setAssetId(assetId);
        d.setResult(result);
        return d;
    }

    private AssetInfo asset(Long assetId) {
        AssetInfo a = new AssetInfo();
        a.setAssetId(assetId);
        a.setAssetCode("ZC-" + assetId);
        a.setAssetName("资产" + assetId);
        a.setStatus("0");
        return a;
    }

    @Test
    void 覆盖不全_拒绝结算且不写盘点单() {
        when(checkMapper.selectById(7L)).thenReturn(check("0"));
        when(detailMapper.selectByCheckId(7L)).thenReturn(List.of(detail(1L, "正常"), detail(2L, "正常")));
        when(assetInfoMapper.selectAllActive(null, null)).thenReturn(List.of(asset(1L), asset(2L), asset(3L)));

        BizException e = assertThrows(BizException.class, () -> service.finish(7L));

        assertEquals(ErrorCode.CHECK_INCONSISTENT, e.getCode());
        assertTrue(e.getMessage().contains("盘点覆盖不全"));
        verify(checkMapper, never()).update(any(AssetCheck.class));
        verify(assetInfoMapper, never()).markChecked(any(), any());
    }

    @Test
    void 明细含台账外资产_记盘盈并结算() {
        when(checkMapper.selectById(7L)).thenReturn(check("0"));
        when(detailMapper.selectByCheckId(7L)).thenReturn(List.of(detail(1L, "正常"), detail(99L, "正常")));
        when(assetInfoMapper.selectAllActive(null, null)).thenReturn(List.of(asset(1L)));
        // 99 在明细里出现，但台账中不存在 → 盘盈
        when(assetInfoMapper.selectById(99L)).thenReturn(null);

        service.finish(7L);

        ArgumentCaptor<AssetCheck> captor = ArgumentCaptor.forClass(AssetCheck.class);
        verify(checkMapper).update(captor.capture());
        AssetCheck patch = captor.getValue();
        assertEquals(1, patch.getSurplusCount(), "账外资产应计入盘盈");
        assertEquals(2, patch.getTotalCount());
        assertEquals(2, patch.getMatchedCount());
        assertEquals("1", patch.getStatus());
        verify(assetInfoMapper).markChecked(List.of(1L, 99L), "2026-06-30");
    }

    @Test
    void 全覆盖且无账外资产_盘盈为0() {
        when(checkMapper.selectById(7L)).thenReturn(check("0"));
        when(detailMapper.selectByCheckId(7L)).thenReturn(List.of(detail(1L, "正常"), detail(2L, "盘亏")));
        when(assetInfoMapper.selectAllActive(null, null)).thenReturn(List.of(asset(1L), asset(2L)));

        service.finish(7L);

        ArgumentCaptor<AssetCheck> captor = ArgumentCaptor.forClass(AssetCheck.class);
        verify(checkMapper).update(captor.capture());
        AssetCheck patch = captor.getValue();
        assertEquals(0, patch.getSurplusCount());
        assertEquals(1, patch.getMissingCount());
        assertEquals("1", patch.getStatus());
    }

    @Test
    void 已完成的盘点单不可重复结算() {
        when(checkMapper.selectById(7L)).thenReturn(check("1"));

        BizException e = assertThrows(BizException.class, () -> service.finish(7L));

        assertEquals(400, e.getCode());
        verify(checkMapper, never()).update(any(AssetCheck.class));
    }
}
