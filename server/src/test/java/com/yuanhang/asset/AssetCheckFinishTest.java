package com.yuanhang.asset;

import com.yuanhang.asset.asset.service.CheckRules;
import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 盘点结算前的一致性校验（CheckRules.assertBalanced）。
 *
 * <p>背景：生成明细时每条默认判定为"正常"，所以账实相符的盘点单必然平账。
 * 但如果某条明细的 result 是 null 或无法识别的值，它不会落入四类中的任何一类，
 * 四类之和就会小于明细总数——这种账如果被悄悄结算，差异就从报表里消失了。
 * 因此 finish 在写库前必须断言：四类之和 == 明细总数。
 */
class AssetCheckFinishTest {

    @Test
    void 平账_四类之和等于明细总数_放行() {
        // 12 条明细：10 正常 + 1 盘亏 + 1 毁损
        assertDoesNotThrow(() -> CheckRules.assertBalanced(12, 10, 1, 1, 0));
        // 全为正常同样成立
        assertDoesNotThrow(() -> CheckRules.assertBalanced(7, 7, 0, 0, 0));
    }

    @Test
    void 一条明细判定结果为空或未知_计数之和小于总数_拒绝() {
        // 12 条明细里，9 条正常 + 1 盘亏 + 1 状态异常 = 11 条可归类，
        // 剩下 1 条的 result 为 null / 未知值 → 必须拒绝
        BizException e = assertThrows(BizException.class,
                () -> CheckRules.assertBalanced(12, 9, 1, 0, 1));
        assertEquals(ErrorCode.CHECK_INCONSISTENT, e.getCode());
        assertTrue(e.getMessage().contains("盘点数据不一致"));
        assertTrue(e.getMessage().contains("1 条"));
    }

    @Test
    void 全部明细未判定_拒绝() {
        BizException e = assertThrows(BizException.class,
                () -> CheckRules.assertBalanced(5, 0, 0, 0, 0));
        assertEquals(ErrorCode.CHECK_INCONSISTENT, e.getCode());
    }

    @Test
    void 空盘点单_零条明细_放行() {
        assertDoesNotThrow(() -> CheckRules.assertBalanced(0, 0, 0, 0, 0));
    }

    // ── 覆盖率校验：范围资产必须全部出现在明细里 ──

    @Test
    void 范围资产全部出现在明细_放行且无盘盈() {
        assertTrue(CheckRules.assertScopeCovered(List.of(1L, 2L, 3L), List.of(3L, 2L, 1L)).isEmpty());
        // 空范围 + 空明细同样放行（新建的盘点单尚未生成明细时不应误报）
        assertTrue(CheckRules.assertScopeCovered(List.of(), List.of()).isEmpty());
    }

    @Test
    void 明细漏了范围内资产_覆盖不全_拒绝结算() {
        BizException e = assertThrows(BizException.class,
                () -> CheckRules.assertScopeCovered(List.of(1L, 2L, 3L), List.of(1L, 2L)));
        assertEquals(ErrorCode.CHECK_INCONSISTENT, e.getCode());
        assertTrue(e.getMessage().contains("盘点覆盖不全"));
        assertTrue(e.getMessage().contains("3 项"));
        assertTrue(e.getMessage().contains("缺少 1 项"));
        assertTrue(e.getMessage().contains("3")); // 缺失资产的 ID 出现在报文里
    }

    @Test
    void 明细出现范围外资产_作为盘盈候选返回而不是报错() {
        List<Long> surplus = CheckRules.assertScopeCovered(List.of(1L, 2L), List.of(1L, 2L, 99L));
        assertEquals(List.of(99L), surplus);
    }
}
