package com.xhzb.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xhzb.ai.domain.AiChatConversation;
import com.xhzb.ai.domain.AiChatMessage;
import com.xhzb.ai.domain.ChatConversation;
import com.xhzb.ai.domain.ChatMessage;
import com.xhzb.ai.mapper.AiChatConversationMapper;
import com.xhzb.ai.mapper.AiChatMessageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 聊天历史服务（MySQL 持久化，按用户 + 会话隔离）
 *
 * - 会话存 ai_chat_conversation，消息存 ai_chat_message
 * - 服务重启后历史仍在
 * - 不同用户之间的会话完全隔离
 */
@Service
public class ChatHistoryService {

    private static final Logger log = LoggerFactory.getLogger(ChatHistoryService.class);

    private final AiChatConversationMapper conversationMapper;
    private final AiChatMessageMapper messageMapper;

    public ChatHistoryService(AiChatConversationMapper conversationMapper,
                              AiChatMessageMapper messageMapper) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
    }

    /**
     * 获取某用户的所有会话（按更新时间倒序）
     */
    public List<ChatConversation> listConversations(Long userId) {
        List<AiChatConversation> entities = conversationMapper.selectList(
                new LambdaQueryWrapper<AiChatConversation>()
                        .eq(AiChatConversation::getUserId, userId)
                        .orderByDesc(AiChatConversation::getUpdateTime));
        if (entities.isEmpty()) {
            return Collections.emptyList();
        }
        return entities.stream()
                .map(e -> new ChatConversation(e.getId(), e.getName()))
                .collect(Collectors.toList());
    }

    /**
     * 获取某个会话（严格按用户隔离），含消息列表
     */
    public ChatConversation getConversation(Long userId, String chatId) {
        AiChatConversation entity = conversationMapper.selectOne(
                new LambdaQueryWrapper<AiChatConversation>()
                        .eq(AiChatConversation::getId, chatId)
                        .eq(AiChatConversation::getUserId, userId));
        if (entity == null) {
            return null;
        }
        ChatConversation conv = new ChatConversation(entity.getId(), entity.getName());
        // 按时间正序读取消息
        List<AiChatMessage> msgs = messageMapper.selectList(
                new LambdaQueryWrapper<AiChatMessage>()
                        .eq(AiChatMessage::getConversationId, chatId)
                        .orderByAsc(AiChatMessage::getCreateTime)
                        .orderByAsc(AiChatMessage::getId));
        List<ChatMessage> chatMessages = new ArrayList<>();
        for (AiChatMessage m : msgs) {
            chatMessages.add(new ChatMessage(m.getRole(), m.getContent()));
        }
        conv.setMessages(chatMessages);
        return conv;
    }

    /**
     * 创建或获取会话（严格按用户隔离）
     */
    public ChatConversation getOrCreate(Long userId, String chatId, String firstUserMessage) {
        AiChatConversation entity = conversationMapper.selectOne(
                new LambdaQueryWrapper<AiChatConversation>()
                        .eq(AiChatConversation::getId, chatId)
                        .eq(AiChatConversation::getUserId, userId));
        if (entity == null) {
            String name = firstUserMessage != null && firstUserMessage.length() > 20
                    ? firstUserMessage.substring(0, 20) + "..." : firstUserMessage;
            entity = new AiChatConversation();
            entity.setId(chatId);
            entity.setUserId(userId);
            entity.setName(name);
            conversationMapper.insert(entity);
            log.info("新建会话: userId={}, chatId={}", userId, chatId);
        }
        return new ChatConversation(entity.getId(), entity.getName());
    }

    /**
     * 追加一条消息
     */
    public void appendMessage(Long userId, String chatId, ChatMessage message) {
        // 确保会话存在
        getOrCreate(userId, chatId, message.getContent());
        // 插入消息
        AiChatMessage msg = new AiChatMessage();
        msg.setConversationId(chatId);
        msg.setRole(message.getRole());
        msg.setContent(message.getContent());
        messageMapper.insert(msg);
        // 刷新会话更新时间，让最近对话排前面
        AiChatConversation update = new AiChatConversation();
        update.setId(chatId);
        update.setUpdateTime(new Date());
        conversationMapper.updateById(update);
    }

    /**
     * 删除会话（同时删除该会话的所有消息）
     */
    public void deleteConversation(Long userId, String chatId) {
        // 校验属于当前用户，防止跨用户删除
        AiChatConversation entity = conversationMapper.selectOne(
                new LambdaQueryWrapper<AiChatConversation>()
                        .eq(AiChatConversation::getId, chatId)
                        .eq(AiChatConversation::getUserId, userId));
        if (entity == null) {
            return;
        }
        conversationMapper.deleteById(chatId);
        messageMapper.delete(new LambdaQueryWrapper<AiChatMessage>()
                .eq(AiChatMessage::getConversationId, chatId));
    }

    /**
     * 重命名会话
     */
    public void renameConversation(Long userId, String chatId, String name) {
        AiChatConversation entity = conversationMapper.selectOne(
                new LambdaQueryWrapper<AiChatConversation>()
                        .eq(AiChatConversation::getId, chatId)
                        .eq(AiChatConversation::getUserId, userId));
        if (entity != null) {
            entity.setName(name);
            conversationMapper.updateById(entity);
        }
    }
}
