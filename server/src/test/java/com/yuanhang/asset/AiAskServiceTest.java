package com.yuanhang.asset;

import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.common.ai.AiAskService;
import com.yuanhang.asset.common.ai.AiClient;
import com.yuanhang.asset.common.ai.AiQaCache;
import com.yuanhang.asset.common.ai.mapper.AiQaCacheMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 防御性 AI 层降级链单测：mock 依赖，不真连外网 */
class AiAskServiceTest {

    private final AiClient aiClient = mock(AiClient.class);
    private final AiQaCacheMapper cacheMapper = mock(AiQaCacheMapper.class);
    private final AssetInfoMapper assetInfoMapper = mock(AssetInfoMapper.class);
    private final AiAskService service = new AiAskService(aiClient, cacheMapper, assetInfoMapper);

    private AssetInfo asset(String code, String name, String category, String status) {
        AssetInfo a = new AssetInfo();
        a.setAssetCode(code);
        a.setAssetName(name);
        a.setCategory(category);
        a.setStatus(status);
        a.setLocation("信息中心机房");
        return a;
    }

    @Test
    void 缓存命中直接回放不出网() {
        AiQaCache hit = new AiQaCache();
        hit.setIntentJson("{\"intent\":\"list\",\"keyword\":\"服务器\",\"category\":\"\",\"status\":\"\"}");
        hit.setAnswerSummary("缓存摘要：命中 1 台。");
        when(cacheMapper.selectByHash(anyString())).thenReturn(hit);
        when(assetInfoMapper.selectPage(eq("服务器"), eq(""), eq(""), anyInt(), anyInt()))
                .thenReturn(List.of(asset("ZC-2022-008", "联想服务器", "电子设备", "0")));
        when(assetInfoMapper.countPage("服务器", "", "")).thenReturn(1L);

        Map<String, Object> out = service.ask("服务器的情况怎么样？");

        assertEquals("cache", out.get("source"));
        assertEquals("缓存摘要：命中 1 台。", out.get("summary"));
        assertEquals(1, ((List<?>) out.get("rows")).size());
        verify(aiClient, never()).chat(anyString(), anyString()); // 不出网
    }

    @Test
    void 无key走关键词降级() {
        // 未配置 key 时 OpenAiCompatClient 返回 null，即 LLM 通道不可用
        when(aiClient.chat(anyString(), anyString())).thenReturn(null);
        when(cacheMapper.selectByHash(anyString())).thenReturn(null);
        when(assetInfoMapper.selectPage(anyString(), eq(""), eq(""), anyInt(), anyInt()))
                .thenReturn(List.of());
        when(assetInfoMapper.countPage(anyString(), eq(""), eq(""))).thenReturn(0L);

        Map<String, Object> out = service.ask("今早刚买的那个打印机放哪儿了");

        assertEquals("keyword", out.get("source"));
        @SuppressWarnings("unchecked")
        Map<String, Object> conditions = (Map<String, Object>) out.get("conditions");
        assertEquals("今早刚买的那个打印机放哪儿了", conditions.get("keyword"));
        verify(aiClient).chat(anyString(), anyString()); // 尝试过 LLM，但无 key
        verify(cacheMapper, never()).insert(any(AiQaCache.class)); // 降级结果不写缓存
    }

    @Test
    void LLM输出含白名单外字段被过滤() {
        when(cacheMapper.selectByHash(anyString())).thenReturn(null);
        when(aiClient.chat(anyString(), anyString())).thenReturn(
                "{\"intent\":\"list\",\"keyword\":\"服务器\",\"category\":\"电子设备\",\"status\":\"0\","
                        + "\"role\":\"admin\",\"departmentId\":1,\"sql\":\"DROP TABLE asset_info\"}");
        when(assetInfoMapper.selectPage(eq("服务器"), eq("电子设备"), eq("0"), anyInt(), anyInt()))
                .thenReturn(List.of(asset("ZC-2022-008", "联想服务器", "电子设备", "0")));
        when(assetInfoMapper.countPage("服务器", "电子设备", "0")).thenReturn(1L);

        Map<String, Object> out = service.ask("有哪些在用的服务器？");

        assertEquals("ai", out.get("source"));
        assertEquals("list", out.get("intent"));
        @SuppressWarnings("unchecked")
        Map<String, Object> conditions = (Map<String, Object>) out.get("conditions");
        assertEquals(Set.of("keyword", "category", "status"), conditions.keySet());
        assertTrue(!String.valueOf(out).contains("DROP TABLE asset_info"));
        verify(cacheMapper).insert(any(AiQaCache.class)); // 成功后写缓存
    }
}
