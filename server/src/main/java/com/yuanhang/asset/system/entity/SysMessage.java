package com.yuanhang.asset.system.entity;

import java.time.LocalDateTime;

/** 站内信（G6 消息通知）：待办与预警的主动触达载体。 */
public class SysMessage {

    private Long id;
    private String title;
    private String content;
    /** 消息类型：todo 待办 / warn 预警 / info 通知。 */
    private String type;
    /** 业务类型（borrow/scrap/repair），用于跳转与去重。 */
    private String bizType;
    private Long bizId;
    /** 接收人用户名。 */
    private String receiver;
    /** 0 未读 / 1 已读。 */
    private String status;
    private LocalDateTime createTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getBizType() {
        return bizType;
    }

    public void setBizType(String bizType) {
        this.bizType = bizType;
    }

    public Long getBizId() {
        return bizId;
    }

    public void setBizId(Long bizId) {
        this.bizId = bizId;
    }

    public String getReceiver() {
        return receiver;
    }

    public void setReceiver(String receiver) {
        this.receiver = receiver;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
