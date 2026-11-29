package com.yuanhang.asset;

import com.yuanhang.asset.common.ai.AiModels;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AI 模型名配置守卫。
 * 背景：DeepSeek 公开 API 没有 {@code deepseek-flash}，配了这个名字只会在调用时 404，
 * 然后被 AI 三级降级链静默吞掉——演示看着自洽，配置其实是错的。这里把「配置里的模型名
 * 必须在白名单内」固化成断言，改错名字时在测试阶段就失败，而不是等到线上看不到回答。
 */
class AiModelConfigTest {

    private static Map<String, Object> loadApplicationYml() {
        try (InputStream in = AiModelConfigTest.class.getResourceAsStream("/application.yml")) {
            assertNotNull(in, "classpath 下应有 application.yml");
            Object root = new Yaml().load(new InputStreamReader(in, StandardCharsets.UTF_8));
            assertTrue(root instanceof Map, "application.yml 顶层应是 YAML 映射");
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) root;
            return map;
        } catch (Exception e) {
            throw new IllegalStateException("读取 application.yml 失败", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Object navigate(Map<String, Object> root, String... keys) {
        Object node = root;
        for (String key : keys) {
            assertTrue(node instanceof Map, "配置路径 " + String.join(".", keys) + " 在 " + key + " 处断开");
            node = ((Map<String, Object>) node).get(key);
            assertNotNull(node, "缺少配置项 " + key);
        }
        return node;
    }

    @Test
    void 配置文件里的模型名在白名单内() {
        String model = String.valueOf(navigate(loadApplicationYml(), "app", "ai", "model"));
        assertTrue(AiModels.isSupported(model),
                "app.ai.model=" + model + " 不在 DeepSeek 公开模型名白名单 " + AiModels.SUPPORTED + " 内");
        assertEquals(AiModels.DEFAULT_MODEL, model, "默认对话模型应为 deepseek-chat");
    }

    @Test
    void 代码默认值同样在白名单内且旧错误名被拒绝() {
        assertTrue(AiModels.isSupported(AiModels.DEFAULT_MODEL));
        assertTrue(AiModels.isSupported(AiModels.REASONER_MODEL));
        assertTrue(AiModels.isSupported(" deepseek-chat "), "应容忍首尾空白");
        // 回归：曾经写错的配置名，公开 API 无此模型
        assertFalse(AiModels.isSupported("deepseek-flash"));
        assertFalse(AiModels.isSupported(null));
    }
}
