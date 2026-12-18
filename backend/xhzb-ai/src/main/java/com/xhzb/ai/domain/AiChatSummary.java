package com.xhzb.ai.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.io.Serializable;
import java.util.Date;

/**
 * 会话摘要（对应 ai_chat_summary 表）
 *
 * 一段长对话会被压缩成摘要，摘要里保留长者情况、预算、已确认结论等关键信息，
 * lastMessageId 之前的历史消息不再逐条带给大模型，只带摘要 + 最近若干条原文。
 */
@TableName("ai_chat_summary")
public class AiChatSummary implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 会话ID（一个会话一条摘要） */
    @TableId(type = IdType.INPUT)
    private String conversationId;

    /** 摘要正文 */
    private String summary;

    /** 已压缩到的最后一条消息ID */
    private Long lastMessageId;

    /** 已压缩的消息条数（累计） */
    private Integer compressedCount;

    private Date updateTime;

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public Long getLastMessageId() {
        return lastMessageId;
    }

    public void setLastMessageId(Long lastMessageId) {
        this.lastMessageId = lastMessageId;
    }

    public Integer getCompressedCount() {
        return compressedCount;
    }

    public void setCompressedCount(Integer compressedCount) {
        this.compressedCount = compressedCount;
    }

    public Date getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(Date updateTime) {
        this.updateTime = updateTime;
    }
}
