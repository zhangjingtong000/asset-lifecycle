package com.yuanhang.asset.web;

import com.yuanhang.asset.common.Result;
import com.yuanhang.asset.common.TableData;
import com.yuanhang.asset.system.entity.SysMessage;
import com.yuanhang.asset.system.mapper.SysMessageMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * G6 站内信：当前用户的待办 / 预警消息，支持未读筛选与标记已读。
 * 接收人恒为当前登录用户（取自拦截器还原的身份），不接受前端指定，避免越权读信。
 */
@RestController
@RequestMapping("/message")
public class MessageController {

    private final SysMessageMapper messageMapper;

    public MessageController(SysMessageMapper messageMapper) {
        this.messageMapper = messageMapper;
    }

    @GetMapping("/list")
    public Result<TableData<SysMessage>> list(@RequestParam(defaultValue = "") String unreadOnly,
                                              @RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "20") int size,
                                              HttpServletRequest request) {
        String receiver = (String) request.getAttribute("username");
        boolean unread = "1".equals(unreadOnly) || "true".equalsIgnoreCase(unreadOnly);
        int offset = (page - 1) * Math.max(1, size);
        List<SysMessage> records = messageMapper.selectByReceiver(receiver, unread, offset, size);
        return Result.ok(TableData.of(records, messageMapper.countByReceiver(receiver, unread)));
    }

    @GetMapping("/unread-count")
    public Result<Long> unreadCount(HttpServletRequest request) {
        String receiver = (String) request.getAttribute("username");
        return Result.ok(messageMapper.countByReceiver(receiver, true));
    }

    @PutMapping("/read")
    public Result<Void> read(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        String receiver = (String) request.getAttribute("username");
        Object raw = body.get("ids");
        if (raw == null || String.valueOf(raw).isBlank()) {
            return Result.ok();
        }
        List<Long> ids = Arrays.stream(String.valueOf(raw).split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).map(Long::valueOf).toList();
        messageMapper.markRead(receiver, ids);
        return Result.ok();
    }

    @PutMapping("/read-all")
    public Result<Void> readAll(HttpServletRequest request) {
        String receiver = (String) request.getAttribute("username");
        messageMapper.markAllRead(receiver);
        return Result.ok();
    }
}
