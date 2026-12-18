package com.xhzb.ai.domain;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 会话（一个 chatId 对应一段对话）
 */
public class ChatConversation implements Serializable {
    private static final long serialVersionUID = 1L;

    private String id;

    /** 会话名称（取第一条用户消息前若干字符） */
    private String name;

    /** 对话消息列表 */
    private List<ChatMessage> messages = new ArrayList<>();

    public ChatConversation() {
    }

    public ChatConversation(String id, String name) {
        this.id = id;
        this.name = name;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public List<ChatMessage> getMessages() {
        return messages;
    }

    public void setMessages(List<ChatMessage> messages) {
        this.messages = messages;
    }
}
