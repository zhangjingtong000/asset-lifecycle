package com.yuanhang.asset.web;

import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.common.ai.AiAskService;
import com.yuanhang.asset.security.RequirePerm;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 智能查询（防御性 AI 层）：自然语言 → 查询意图 → 复用现有列表/统计查询。
 * 响应 data：{intent, conditions, summary, rows|stats, total, source: cache|ai|keyword}，
 * rows 结构与 /asset/info/list 同构；AI 通道不引入新业务错误码。
 */
@RestController
@RequestMapping("/ai")
public class AiAskController {

    private final AiAskService aiAskService;

    public AiAskController(AiAskService aiAskService) {
        this.aiAskService = aiAskService;
    }

    @PostMapping("/ask")
    @RequirePerm("ai:ask")
    public Result<Map<String, Object>> ask(@RequestBody Map<String, Object> body) {
        Object question = body == null ? null : body.get("question");
        return Result.ok(aiAskService.ask(question == null ? "" : String.valueOf(question)));
    }
}
