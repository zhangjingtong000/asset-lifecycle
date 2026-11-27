package com.yuanhang.asset.asset.service;

import com.yuanhang.asset.common.BizException;
import com.yuanhang.asset.common.ErrorCode;

/**
 * 盘点判定规则。
 * 实盘状态与账面状态使用同一词表（在用/借出/维修中），
 * 另有两个特殊实盘结果：缺失（找不到资产）、毁损（资产损坏）。
 *
 * <p>判定之外还兜一条结算不变量：四类判定结果的计数之和必须等于明细总数。
 * 生成明细时每条默认"正常"，所以账实相符的盘点单必然平账；
 * 一旦某条明细的判定结果为 null 或未知值，它不会落入任何一类，
 * 计数之和就会小于总数——这种账不能在结算时被悄悄吞掉。
 */
public class CheckRules {

    public static final String R_MATCH = "正常";
    public static final String R_MISSING = "盘亏";
    public static final String R_DAMAGED = "毁损";
    public static final String R_ABNORMAL = "状态异常";

    private CheckRules() {
    }

    public static String judge(String expectedStatus, String actualStatus) {
        if ("缺失".equals(actualStatus)) {
            return R_MISSING;
        }
        if ("毁损".equals(actualStatus)) {
            return R_DAMAGED;
        }
        if ("正常".equals(actualStatus)) {
            // "正常"表示核录人确认资产在场且与账面一致
            return R_MATCH;
        }
        return actualStatus.equals(expectedStatus) ? R_MATCH : R_ABNORMAL;
    }

    /**
     * 结算前的一致性校验：四类判定结果的计数之和必须等于明细总数。
     *
     * @param total    本次盘点明细总条数（写入 totalCount 的值）
     * @param matched  判定为"正常"的条数
     * @param missing  判定为"盘亏"的条数
     * @param damaged  判定为"毁损"的条数
     * @param abnormal 判定为"状态异常"的条数
     * @throws BizException 计数之和不等于总条数时抛出（错误码 4203）
     */
    public static void assertBalanced(int total, int matched, int missing, int damaged, int abnormal) {
        int classified = matched + missing + damaged + abnormal;
        if (classified != total) {
            throw new BizException(ErrorCode.CHECK_INCONSISTENT,
                    "盘点数据不一致：共 " + total + " 条明细，其中 " + classified
                            + " 条有判定结果（正常 / 盘亏 / 毁损 / 状态异常），"
                            + "其余 " + (total - classified) + " 条的判定结果缺失或无法识别。"
                            + "请先补齐这些明细的核录，再完成盘点。");
        }
    }
}
