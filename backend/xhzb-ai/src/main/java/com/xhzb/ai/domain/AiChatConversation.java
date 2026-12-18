package com.xhzb.ai.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.io.Serializable;
import java.util.Date;

/**
 * AI 聊天会话（对应 ai_chat_conversation 表）
 */
@TableName("ai_chat_conversation")
public class AiChatConversation implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 会话ID（前端传入的 UUID） */
    @TableId(type = IdType.INPUT)
    private String id;

    /** 用户ID */
    private Long userId;

    /** 会话名称（取首条消息前20字） */
    private String name;

    private Date createTime;

    private Date updateTime;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Date getCreateTime() {
        return createTime;
    }

    public void setCreateTime(Date createTime) {
        this.createTime = createTime;
    }

    public Date getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(Date updateTime) {
        this.updateTime = updateTime;
    }
}
