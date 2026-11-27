package com.yuanhang.asset.common.ai;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.yuanhang.asset.asset.entity.AssetInfo;
import com.yuanhang.asset.asset.mapper.AssetInfoMapper;
import com.yuanhang.asset.common.ai.mapper.AiQaCacheMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 智能查询服务（防御性 AI 层核心）：三级降级链
 * ① 缓存命中（question 归一化 sha256 → ai_qa_cache）→ 回放 intent_json 复查
 * ② LLM 意图解析（AiClient SPI）→ 输出白名单字段过滤 → 复用现有列表/统计查询 → 成功写缓存
 * ③ 关键词降级（question 原串作 keyword 走列表查询）
 * 任何一级失败静默进入下一级；AI 不生成业务数据，一切数字来自数据库条件查询；
 * 不抛业务异常、不引入新错误码。
 */
@Service
public class AiAskService {

    private static final Logger log = LoggerFactory.getLogger(AiAskService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 意图 JSON 白名单：四个字段之外的 LLM 输出一律丢弃（防提示注入产生越权条件） */
    private static final Set<String> STATUS_ALLOWED = Set.of("", "0", "1", "2", "3");
    private static final int MAX_QUESTION_LEN = 200;

    private static final String SYSTEM_PROMPT = """
            你是固定资产系统的查询意图解析器。把用户问题解析为查询条件，只输出一个 JSON 对象，\
            不要输出任何解释文字或代码块标记。JSON 固定格式：\
            {"intent":"list或stats","keyword":"","category":"","status":""}
            - intent：问数量/统计/分布/汇总用 stats；问具体资产有哪些/列表用 list
            - keyword：资产名称或编号的关键词，没有则空字符串
            - category：资产分类（如 电子设备、办公设备、IT 基础设施、办公家具、车辆），没有则空字符串
            - status：在用=0、借出=1、维修中=2、已报废=3，没有则空字符串""";

    private final AiClient aiClient;
    private final AiQaCacheMapper cacheMapper;
    private final AssetInfoMapper assetInfoMapper;

    public AiAskService(AiClient aiClient, AiQaCacheMapper cacheMapper,
                        AssetInfoMapper assetInfoMapper) {
        this.aiClient = aiClient;
        this.cacheMapper = cacheMapper;
        this.assetInfoMapper = assetInfoMapper;
    }

    public Map<String, Object> ask(String question) {
        String trimmed = question == null ? "" : question.trim();
        String norm = normalize(trimmed);
        String hash = sha256Hex(norm);

        // ① 缓存命中 → 回放
        try {
            AiQaCache hit = cacheMapper.selectByHash(hash);
            if (hit != null && hit.getIntentJson() != null && !hit.getIntentJson().isBlank()) {
                Map<String, Object> intent = parseIntentJson(hit.getIntentJson());
                if (intent != null) {
                    String summary = hit.getAnswerSummary() == null || hit.getAnswerSummary().isBlank()
                            ? null : hit.getAnswerSummary();
                    return execute(intent, "cache", summary);
                }
            }
        } catch (Exception e) {
            log.debug("缓存回放失败，进入下一级：{}", e.getClass().getSimpleName());
        }

        // ② LLM 意图解析 → 复用现有查询 → 写缓存
        Map<String, Object> intent = parseIntentByLlm(trimmed);
        if (intent != null) {
            try {
                Map<String, Object> out = execute(intent, "ai", null);
                writeCache(hash, norm, intent, (String) out.get("summary"));
                return out;
            } catch (Exception e) {
                log.debug("AI 意图执行失败，进入下一级：{}", e.getClass().getSimpleName());
            }
        }

        // ③ 关键词降级
        return keywordFallback(trimmed);
    }

    /** 归一化：去除全部空白 + 转小写（种子注入与查询两侧共用同一逻辑） */
    public static String normalize(String question) {
        return (question == null ? "" : question.replaceAll("\\s+", ""))
                .toLowerCase(Locale.ROOT);
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 超长输入（>200 字）直接按关键词降级（spec 第 3 节安全口径） */
    private Map<String, Object> parseIntentByLlm(String question) {
        if (question.isEmpty() || question.length() > MAX_QUESTION_LEN) {
            return null;
        }
        try {
            String content = aiClient == null ? null : aiClient.chat(SYSTEM_PROMPT, question);
            return parseIntentJson(content);
        } catch (Exception e) {
            log.debug("LLM 调用失败，走降级：{}", e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * 解析意图 JSON 并做白名单过滤：只保留 intent/keyword/category/status 四个字段，
     * intent 非法、JSON 解析失败返回 null（= 走降级）；status 限定四态编码，越界清空。
     */
    Map<String, Object> parseIntentJson(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        try {
            String json = stripFences(content.trim());
            JsonNode node = MAPPER.readTree(json);
            String intent = node.path("intent").asText("");
            if (!"list".equals(intent) && !"stats".equals(intent)) {
                return null;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("intent", intent);
            out.put("keyword", cap(node.path("keyword").asText(""), 50));
            out.put("category", cap(node.path("category").asText(""), 30));
            String status = cap(node.path("status").asText(""), 1);
            out.put("status", STATUS_ALLOWED.contains(status) ? status : "");
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** 容忍 LLM 输出被 ```json ... ``` 代码块包裹：截取首个 { 到最后一个 } */
    private static String stripFences(String text) {
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        return (start >= 0 && end > start) ? text.substring(start, end + 1) : text;
    }

    private static String cap(String s, int max) {
        String v = s == null ? "" : s.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }

    /** 按意图执行查询（复用现有列表/统计口径），summary 可由缓存回放覆盖 */
    private Map<String, Object> execute(Map<String, Object> intent, String source, String overrideSummary) {
        String type = String.valueOf(intent.get("intent"));
        String keyword = str(intent.get("keyword"));
        String category = str(intent.get("category"));
        String status = str(intent.get("status"));

        List<AssetInfo> rows = assetInfoMapper.selectPage(keyword, category, status, 0, 50);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("intent", type);
        Map<String, Object> conditions = new LinkedHashMap<>();
        conditions.put("keyword", keyword);
        conditions.put("category", category);
        conditions.put("status", status);
        out.put("conditions", conditions);

        if ("stats".equals(type)) {
            out.put("total", rows.size());
            out.put("stats", buildStats(rows));
            out.put("rows", List.of());
            out.put("summary", overrideSummary != null ? overrideSummary : statsSummary(rows));
        } else {
            long total = assetInfoMapper.countPage(keyword, category, status);
            out.put("total", total);
            out.put("rows", rows);
            out.put("summary", overrideSummary != null ? overrideSummary : listSummary(total));
        }
        out.put("source", source);
        return out;
    }

    private Map<String, Object> buildStats(List<AssetInfo> rows) {
        Map<String, String> statusText = Map.of(
                "0", "在用", "1", "借出", "2", "维修中", "3", "已报废");
        Map<String, Integer> byStatus = new LinkedHashMap<>();
        Map<String, Integer> byCategory = new LinkedHashMap<>();
        BigDecimal totalValue = BigDecimal.ZERO;
        for (AssetInfo a : rows) {
            byStatus.merge(a.getStatus() == null ? "未知" : a.getStatus(), 1, Integer::sum);
            byCategory.merge(a.getCategory() == null ? "未知" : a.getCategory(), 1, Integer::sum);
            if (a.getPurchasePrice() != null) {
                totalValue = totalValue.add(a.getPurchasePrice());
            }
        }
        List<Map<String, Object>> statusDist = new ArrayList<>();
        byStatus.forEach((k, v) -> statusDist.add(Map.of("k", k, "text", statusText.getOrDefault(k, "未知"), "v", v)));
        List<Map<String, Object>> categoryDist = new ArrayList<>();
        byCategory.forEach((k, v) -> categoryDist.add(Map.of("k", k, "v", v)));

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", rows.size());
        stats.put("totalValue", totalValue);
        stats.put("statusDist", statusDist);
        stats.put("categoryDist", categoryDist);
        return stats;
    }

    private String statsSummary(List<AssetInfo> rows) {
        Map<String, Long> count = new LinkedHashMap<>();
        rows.forEach(a -> count.merge(a.getStatus() == null ? "" : a.getStatus(), 1L, Long::sum));
        StringBuilder sb = new StringBuilder("统计结果：共 ").append(rows.size()).append(" 台资产");
        if (!count.isEmpty()) {
            sb.append("，其中");
            List<String> parts = new ArrayList<>();
            parts.add("在用 " + count.getOrDefault("0", 0L) + " 台");
            parts.add("借出 " + count.getOrDefault("1", 0L) + " 台");
            parts.add("维修中 " + count.getOrDefault("2", 0L) + " 台");
            parts.add("已报废 " + count.getOrDefault("3", 0L) + " 台");
            sb.append(String.join("、", parts));
        }
        sb.append("。");
        return sb.toString();
    }

    private String listSummary(long total) {
        return "已按条件查询资产台账，共命中 " + total + " 台资产。";
    }

    private Map<String, Object> keywordFallback(String question) {
        String keyword = question.length() > 50 ? question.substring(0, 50) : question;
        Map<String, Object> intent = new LinkedHashMap<>();
        intent.put("intent", "list");
        intent.put("keyword", keyword);
        intent.put("category", "");
        intent.put("status", "");
        Map<String, Object> out = execute(intent, "keyword", null);
        out.put("summary", "未命中缓存与智能解析，已按关键词「" + keyword + "」检索，共 "
                + out.get("total") + " 台资产。");
        return out;
    }

    private void writeCache(String hash, String norm, Map<String, Object> intent, String summary) {
        try {
            AiQaCache row = new AiQaCache();
            row.setQuestionHash(hash);
            row.setQuestionNorm(cap(norm, 255));
            row.setIntentJson(MAPPER.writeValueAsString(intent));
            row.setAnswerSummary(cap(summary == null ? "" : summary, 1024));
            row.setSource("ai");
            cacheMapper.insert(row);
        } catch (Exception e) {
            log.debug("问答缓存写入失败（不影响返回）：{}", e.getClass().getSimpleName());
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
