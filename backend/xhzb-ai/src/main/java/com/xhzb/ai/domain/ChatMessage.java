package com.xhzb.ai.domain;

import java.io.Serializable;

/**
 * 聊天消息
 */
public class ChatMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 角色：user 或 assistant */
    private String role;

    /** 消息内容 */
    private String content;

    public ChatMessage() {
    }

    public ChatMessage(String role, String content) {
        this.role = role;
        this.content = content;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
