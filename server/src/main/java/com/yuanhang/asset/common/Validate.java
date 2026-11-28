package com.yuanhang.asset.common;

import java.math.BigDecimal;
import java.util.Collection;

/**
 * 服务端参数校验工具（后端强校验）。
 *
 * <p>不引入 Bean Validation 依赖：以静态方法集中做必填 / 长度 / 数值范围 / 格式 / 白名单校验，
 * 校验失败统一抛出携带 4xxx 业务码的 {@link BizException}，由全局异常处理器转成 Result。
 * 前端提示只依赖 message，因此后端码值与文案调整不破坏既有提示逻辑。
 */
public final class Validate {

    private Validate() {
    }

    /** 必填（去空白后非空）。返回去除首尾空白后的值，便于直接落库。 */
    public static String required(String value, String field) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_REQUIRED, field + "不能为空");
        }
        return v;
    }

    /** 必填数值。 */
    public static <T> T required(T value, String field) {
        if (value == null) {
            throw new BizException(ErrorCode.PARAM_REQUIRED, field + "不能为空");
        }
        return value;
    }

    /** 最大长度（允许为空）。 */
    public static void maxLength(String value, int max, String field) {
        if (value != null && value.length() > max) {
            throw new BizException(ErrorCode.PARAM_LENGTH,
                    field + "长度不能超过 " + max + " 个字符");
        }
    }

    /** 最短长度（允许为空时需先做 required 校验）。 */
    public static void minLength(String value, int min, String field) {
        if (value != null && value.trim().length() < min) {
            throw new BizException(ErrorCode.PARAM_LENGTH,
                    field + "长度不能少于 " + min + " 个字符");
        }
    }

    /** 数值范围 [min, max]（允许为空）。 */
    public static void range(BigDecimal value, BigDecimal min, BigDecimal max, String field) {
        if (value == null) {
            return;
        }
        if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
            throw new BizException(ErrorCode.PARAM_RANGE,
                    field + "必须在 " + min.toPlainString() + " ~ " + max.toPlainString() + " 之间");
        }
    }

    /** 整型数值范围 [min, max]（允许为空）。 */
    public static void range(Integer value, int min, int max, String field) {
        if (value == null) {
            return;
        }
        if (value < min || value > max) {
            throw new BizException(ErrorCode.PARAM_RANGE,
                    field + "必须在 " + min + " ~ " + max + " 之间");
        }
    }

    /** 编码格式：字母 / 数字 / 中划线 / 下划线 / 点。 */
    public static void code(String value, String field) {
        if (value != null && !value.isBlank() && !value.matches("[A-Za-z0-9._\\-]{1,64}")) {
            throw new BizException(ErrorCode.PARAM_FORMAT,
                    field + "只能包含字母、数字、中划线、下划线与点");
        }
    }

    /** 取值必须在白名单内（允许为空）。 */
    public static void oneOf(String value, Collection<String> allowed, String field) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!allowed.contains(value)) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    field + "取值不合法，仅支持：" + String.join("/", allowed));
        }
    }
}
