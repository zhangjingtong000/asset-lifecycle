package com.yuanhang.asset.common.ai;

import java.util.Set;

/**
 * DeepSeek 公开 API 的模型名白名单。
 * 端点只认 {@code deepseek-chat} / {@code deepseek-reasoner}，配错名字不会在启动期报错，
 * 而是调用时 404 后被 AI 降级链静默吞掉，所以这里集中声明一份供配置与测试对照。
 */
public final class AiModels {

    /** 对话模型（默认）。 */
    public static final String DEFAULT_MODEL = "deepseek-chat";
    /** 推理模型。 */
    public static final String REASONER_MODEL = "deepseek-reasoner";
    /** 白名单。 */
    public static final Set<String> SUPPORTED = Set.of(DEFAULT_MODEL, REASONER_MODEL);

    private AiModels() {
    }

    public static boolean isSupported(String model) {
        return model != null && SUPPORTED.contains(model.trim());
    }
}
