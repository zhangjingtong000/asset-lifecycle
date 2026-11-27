package com.yuanhang.asset;

import com.yuanhang.asset.asset.service.CheckRules;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CheckRulesTest {

    @Test
    void 实盘与账面一致判为正常() {
        assertEquals(CheckRules.R_MATCH, CheckRules.judge("在用", "在用"));
        assertEquals(CheckRules.R_MATCH, CheckRules.judge("借出", "借出"));
        assertEquals(CheckRules.R_MATCH, CheckRules.judge("维修中", "维修中"));
    }

    @Test
    void 缺失判为盘亏() {
        assertEquals(CheckRules.R_MISSING, CheckRules.judge("在用", "缺失"));
        assertEquals(CheckRules.R_MISSING, CheckRules.judge("借出", "缺失"));
    }

    @Test
    void 毁损判为毁损() {
        assertEquals(CheckRules.R_DAMAGED, CheckRules.judge("在用", "毁损"));
    }

    @Test
    void 实盘为正常且账面一致判为正常() {
        // "正常"是合法实盘录入：资产确实在场且状态与账面一致
        assertEquals(CheckRules.R_MATCH, CheckRules.judge("在用", "正常"));
    }

    @Test
    void 状态不一致判为状态异常() {
        assertEquals(CheckRules.R_ABNORMAL, CheckRules.judge("在用", "借出"));
        assertEquals(CheckRules.R_ABNORMAL, CheckRules.judge("维修中", "在用"));
    }
}
