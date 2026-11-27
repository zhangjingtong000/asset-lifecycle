package com.yuanhang.asset.system;

import com.yuanhang.asset.system.entity.SysMessage;
import com.yuanhang.asset.system.mapper.SysMessageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * G6 站内信通知服务：业务事件 / 定时扫描产生的待办与预警写入 sys_message。
 *
 * <p>通知是旁路能力——写入失败只记日志，绝不影响主业务事务与响应。
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final SysMessageMapper messageMapper;

    public NotificationService(SysMessageMapper messageMapper) {
        this.messageMapper = messageMapper;
    }

    public void push(String receiver, String title, String content, String type, String bizType, Long bizId) {
        if (receiver == null || receiver.isBlank()) {
            return;
        }
        try {
            SysMessage message = new SysMessage();
            message.setTitle(title);
            message.setContent(content);
            message.setType(type);
            message.setBizType(bizType);
            message.setBizId(bizId);
            message.setReceiver(receiver);
            message.setStatus("0");
            messageMapper.insert(message);
        } catch (Exception e) {
            log.warn("站内信写入失败（不影响主流程）: {}", e.getMessage());
        }
    }

    /** 幂等推送：同一接收人 + 业务对象已有未读消息则跳过（定时任务重复扫描用）。 */
    public void pushOnce(String receiver, String title, String content, String type, String bizType, Long bizId) {
        if (receiver == null || receiver.isBlank()) {
            return;
        }
        try {
            if (messageMapper.existsUnread(receiver, bizType, bizId) > 0) {
                return;
            }
            push(receiver, title, content, type, bizType, bizId);
        } catch (Exception e) {
            log.warn("站内信幂等写入失败（不影响主流程）: {}", e.getMessage());
        }
    }
}
