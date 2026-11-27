package com.yuanhang.asset;

import com.yuanhang.asset.asset.entity.AssetCheck;
import com.yuanhang.asset.asset.entity.AssetCheckDetail;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.entity.AssetScrap;
import com.yuanhang.asset.asset.mapper.AssetCheckDetailMapper;
import com.yuanhang.asset.asset.mapper.AssetCheckMapper;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.asset.mapper.AssetScrapMapper;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 盘点结算的覆盖率、盘盈入账与差异处置分支。
 *
 * <p>三条口径：
 * <ul>
 *   <li>范围资产未全部出现在明细 → 拒绝结算，不写盘点单、不回写资产；</li>
 *   <li>明细出现台账中不存在的资产（账外资产）→ 计入 surplus_count 并补建台账记录；</li>
 *   <li>盘亏 / 毁损 → 为台账内资产生成待审批处置单，同一资产已有待审批单时不重复生成。</li>
 * </ul>
 */
class AssetCheckServiceTest {

    private AssetCheckMapper checkMapper;
    private AssetCheckDetailMapper detailMapper;
    private AssetInfoMapper assetInfoMapper;
    private AssetScrapMapper scrapMapper;
    private AssetCheckService service;

    @BeforeEach
    void setUp() {
        checkMapper = Mockito.mock(AssetCheckMapper.class);
        detailMapper = Mockito.mock(AssetCheckDetailMapper.class);
        assetInfoMapper = Mockito.mock(AssetInfoMapper.class);
        scrapMapper = Mockito.mock(AssetScrapMapper.class);
        service = new AssetCheckService(checkMapper, detailMapper, assetInfoMapper, scrapMapper);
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
    void 明细含台账外资产_记盘盈并补建台账记录() {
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

        // 盘盈闭环：账外资产要真的在台账里留下一条记录，而不是只加一个计数
        ArgumentCaptor<AssetInfo> assetCaptor = ArgumentCaptor.forClass(AssetInfo.class);
        verify(assetInfoMapper).insert(assetCaptor.capture());
        AssetInfo created = assetCaptor.getValue();
        assertEquals("PY7-99", created.getAssetCode(), "盘盈编号应可追溯到盘点单与实盘编号");
        assertEquals("未分类", created.getCategory());
        assertEquals("0", created.getStatus(), "盘盈入账即视为在用在册");
        assertEquals(0, created.getNetValue().signum(), "无原值信息时按 0 入账");
        assertTrue(created.getRemark().contains("2026 年中盘点"));
        assertTrue(created.getRemark().contains("99"));
    }

    @Test
    void 盘亏生成待审批处置单() {
        when(checkMapper.selectById(7L)).thenReturn(check("0"));
        when(detailMapper.selectByCheckId(7L)).thenReturn(List.of(detail(1L, "正常"), detail(2L, "盘亏")));
        when(assetInfoMapper.selectAllActive(null, null)).thenReturn(List.of(asset(1L), asset(2L)));
        when(assetInfoMapper.selectById(2L)).thenReturn(asset(2L));
        when(scrapMapper.countPendingByAsset(2L)).thenReturn(0L);

        service.finish(7L);

        ArgumentCaptor<AssetScrap> captor = ArgumentCaptor.forClass(AssetScrap.class);
        verify(scrapMapper).insert(captor.capture());
        AssetScrap scrap = captor.getValue();
        assertEquals(2L, scrap.getAssetId());
        assertEquals("0", scrap.getStatus(), "生成的处置单应处于待审批");
        assertTrue(scrap.getScrapReason().contains("盘亏"));
        assertTrue(scrap.getScrapReason().contains("2026 年中盘点"));
        assertEquals(0, scrap.getNetValueAtScrap().signum(), "净现值为空时按 0 记入处置单");
        // 盘亏只生成处置单，台账记录保持不动（审批通过后才由报废流程改状态）
        verify(assetInfoMapper, never()).deleteByIds(any());
    }

    @Test
    void 毁损生成待审批处置单_且不重复堆单() {
        when(checkMapper.selectById(7L)).thenReturn(check("0"));
        when(detailMapper.selectByCheckId(7L))
                .thenReturn(List.of(detail(1L, "毁损"), detail(2L, "盘亏")));
        when(assetInfoMapper.selectAllActive(null, null)).thenReturn(List.of(asset(1L), asset(2L)));
        when(assetInfoMapper.selectById(1L)).thenReturn(asset(1L));
        when(assetInfoMapper.selectById(2L)).thenReturn(asset(2L));
        // 资产 2 之前已有一张待审批处置单，不应再生成第二张
        when(scrapMapper.countPendingByAsset(1L)).thenReturn(0L);
        when(scrapMapper.countPendingByAsset(2L)).thenReturn(1L);

        service.finish(7L);

        ArgumentCaptor<AssetScrap> captor = ArgumentCaptor.forClass(AssetScrap.class);
        verify(scrapMapper, times(1)).insert(captor.capture());
        assertEquals(1L, captor.getValue().getAssetId());
        assertTrue(captor.getValue().getScrapReason().contains("毁损"));
    }

    @Test
    void 范围外但台账存在的资产不算盘盈() {
        when(checkMapper.selectById(7L)).thenReturn(check("0"));
        when(detailMapper.selectByCheckId(7L))
                .thenReturn(List.of(detail(1L, "正常"), detail(2L, "正常"), detail(3L, "正常")));
        when(assetInfoMapper.selectAllActive(null, null)).thenReturn(List.of(asset(1L), asset(3L)));
        // 2 号资产台账里有，只是不在本次盘点范围（部门 / 分类不匹配）
        when(assetInfoMapper.selectById(2L)).thenReturn(asset(2L));

        service.finish(7L);

        ArgumentCaptor<AssetCheck> captor = ArgumentCaptor.forClass(AssetCheck.class);
        verify(checkMapper).update(captor.capture());
        assertEquals(0, captor.getValue().getSurplusCount());
        verify(assetInfoMapper, never()).insert(any(AssetInfo.class));
    }

    @Test
    void 全覆盖且无账外资产_盘盈为0() {
        when(checkMapper.selectById(7L)).thenReturn(check("0"));
        when(detailMapper.selectByCheckId(7L)).thenReturn(List.of(detail(1L, "正常"), detail(2L, "盘亏")));
        when(assetInfoMapper.selectAllActive(null, null)).thenReturn(List.of(asset(1L), asset(2L)));
        when(assetInfoMapper.selectById(2L)).thenReturn(asset(2L));

        service.finish(7L);

        ArgumentCaptor<AssetCheck> captor = ArgumentCaptor.forClass(AssetCheck.class);
        verify(checkMapper).update(captor.capture());
        AssetCheck patch = captor.getValue();
        assertEquals(0, patch.getSurplusCount());
        assertEquals(1, patch.getMissingCount());
        assertEquals("1", patch.getStatus());
        verify(assetInfoMapper, never()).insert(any(AssetInfo.class));
    }

    @Test
    void 已完成的盘点单不可重复结算() {
        when(checkMapper.selectById(7L)).thenReturn(check("1"));

        BizException e = assertThrows(BizException.class, () -> service.finish(7L));

        assertEquals(400, e.getCode());
        verify(checkMapper, never()).update(any(AssetCheck.class));
    }
}
