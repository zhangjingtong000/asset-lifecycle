package com.yuanhang.asset.common;

/**
 * asset 业务错误码段（F2 错误码体系）。
 *
 * <p>分段约定（与 Result.code 同源，前端按码分流提示）：
 * <ul>
 *   <li>410x —— 参数校验失败（必填 / 长度 / 范围 / 格式 / 非法取值）</li>
 *   <li>420x —— 状态与业务规则冲突（状态机、终态、重复、单据不存在）</li>
 *   <li>430x —— 权限与认证（越权、令牌失效）</li>
 *   <li>440x —— 业务约束与安全防护（登录锁定、限流、引用约束、附件非法）</li>
 *   <li>450x —— 基础设施（schema 迁移失败等，启动期不可恢复）</li>
 * </ul>
 *
 * <p><b>兼容声明</b>：流转状态机等历史路径仍沿用 400/401/403/404 旧码，
 * 其语义已由既有 E2E 回归与前端提示固化，故保留为"遗留码"不再改动；
 * 新增校验与新增业务分支一律使用本类 4xxx 业务码。
 */
public final class ErrorCode {

    private ErrorCode() {
    }

    // ── 410x 参数校验 ──
    /** 必填项缺失。 */
    public static final int PARAM_REQUIRED = 4101;
    /** 长度超限 / 过短。 */
    public static final int PARAM_LENGTH = 4102;
    /** 数值超出允许范围。 */
    public static final int PARAM_RANGE = 4103;
    /** 格式不合法（数字 / 日期 / 编码格式）。 */
    public static final int PARAM_FORMAT = 4104;
    /** 取值不在白名单 / 枚举内。 */
    public static final int PARAM_INVALID = 4105;
    /** 缺少操作对象 ID。 */
    public static final int PARAM_ID_MISSING = 4106;

    // ── 420x 状态与业务规则 ──
    /** 状态机不允许当前操作。 */
    public static final int STATE_CONFLICT = 4201;
    /** 单据已处于终态，不可重复操作。 */
    public static final int STATE_TERMINAL = 4202;
    /** 盘点数据不一致（明细判定缺失或分类计数之和 ≠ 明细总数）。 */
    public static final int CHECK_INCONSISTENT = 4203;
    /** 数据不存在。 */
    public static final int NOT_FOUND = 4204;
    /** 数据重复。 */
    public static final int DUPLICATE = 4209;

    // ── 430x 权限与认证 ──
    /** 无操作权限。 */
    public static final int PERM_DENIED = 4301;
    /** 未登录或令牌失效。 */
    public static final int UNAUTHENTICATED = 4302;

    // ── 440x 业务约束与安全 ──
    /** 登录失败次数超限，账号临时锁定。 */
    public static final int LOGIN_LOCKED = 4401;
    /** 接口请求过于频繁（限流）。 */
    public static final int RATE_LIMITED = 4402;
    /** 数据被下游引用，不可变更 / 删除。 */
    public static final int BIZ_REFERENCED = 4403;
    /** 附件类型 / 大小不合法。 */
    public static final int ATTACH_INVALID = 4404;

    // ── 450x 基础设施 ──
    /** schema 迁移失败（启动期终止）。 */
    public static final int MIGRATION_FAILED = 4501;
}
