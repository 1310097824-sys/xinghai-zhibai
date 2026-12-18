package com.xhzb.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xhzb.ai.domain.AiChatConversation;
import com.xhzb.ai.domain.AiChatMessage;
import com.xhzb.ai.domain.AiChatSummary;
import com.xhzb.ai.domain.ChatMessage;
import com.xhzb.ai.mapper.AiChatConversationMapper;
import com.xhzb.ai.mapper.AiChatMessageMapper;
import com.xhzb.ai.mapper.AiChatSummaryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 会话压缩服务
 *
 * 问题：小智每次只带最近 20 条历史消息，长对话里早期的长者情况、预算、已确认结论
 *      会被直接丢掉，追问时就会"失忆"或答错。
 * 方案：当会话消息数超过阈值时，把"较早的一段对话"交给大模型压成一份摘要
 *      （保留长者情况/预算/已确认结论/未解决问题），原话只保留最近若干条。
 *      下次提问时带给模型的是「摘要 + 最近原文」，上下文长度稳定，长期记忆不丢。
 *
 * 存储：ai_chat_summary（一个会话一条，last_message_id 标记已压缩到哪一条）
 */
@Service
public class ConversationCompressionService {

    private static final Logger log = LoggerFactory.getLogger(ConversationCompressionService.class);

    /** 会话消息数超过该值才触发压缩（约 6 轮问答） */
    public static final int TRIGGER_MESSAGES = 12;

    /** 压缩后仍以原文形式保留的最近消息条数（约 3 轮问答） */
    public static final int KEEP_RECENT_MESSAGES = 6;

    /** 摘要最大字符数，防止摘要本身无限膨胀 */
    private static final int SUMMARY_MAX_CHARS = 600;

    /** 单条消息送进摘要时截断长度 */
    private static final int MESSAGE_TRUNCATE = 300;

    private static final String SUMMARY_SYSTEM_PROMPT = """
            你是养老机构客服机器人"小智"的对话摘要助手。
            请把【历史摘要】和【新的对话片段】合并成一份简洁的对话摘要，要求：
            1. 不超过 400 字，使用第三人称陈述，不要寒暄、不要客套；
            2. 必须保留：长者本人情况（年龄、疾病、自理能力、护理等级）、家属关心的问题、房间类型与预算、
               已经给出的确定结论与关键数字（价格、天数、流程、电话）、尚未解决的问题；
            3. 只写对话里真实出现过的信息，不要推测、不要补充对话中没有的内容；
            4. 如果历史摘要为空，就直接总结新片段。
            """;

    private final AiChatSummaryMapper summaryMapper;
    private final AiChatMessageMapper messageMapper;
    private final AiChatConversationMapper conversationMapper;
    private final ChatClient summaryClient;

    /** 防止同一会话并发重复压缩 */
    private final Set<String> compressing = ConcurrentHashMap.newKeySet();

    public ConversationCompressionService(AiChatSummaryMapper summaryMapper,
                                          AiChatMessageMapper messageMapper,
                                          AiChatConversationMapper conversationMapper,
                                          @Qualifier("deepSeekChatModel") ChatModel chatModel) {
        this.summaryMapper = summaryMapper;
        this.messageMapper = messageMapper;
        this.conversationMapper = conversationMapper;
        this.summaryClient = ChatClient.builder(chatModel).build();
    }

    /**
     * 按需压缩：消息数超过 TRIGGER_MESSAGES 时，把倒数第 KEEP_RECENT_MESSAGES 条之前的对话压成摘要
     *
     * @return 本次是否真的做了压缩
     */
    public boolean compressIfNeeded(Long userId, String chatId) {
        if (chatId == null || chatId.isBlank() || !owns(userId, chatId)) {
            return false;
        }
        List<AiChatMessage> all = listMessages(chatId);
        if (all.size() <= TRIGGER_MESSAGES) {
            return false;
        }
        if (!compressing.add(chatId)) {
            log.debug("会话 {} 正在压缩中，跳过", chatId);
            return false;
        }
        try {
            AiChatSummary existing = getSummaryEntity(chatId);
            long lastCompressedId = existing == null || existing.getLastMessageId() == null
                    ? 0L : existing.getLastMessageId();

            // 只压缩"最近保留窗口"之前的消息，且是上次压缩之后新增的
            int keepFrom = all.size() - KEEP_RECENT_MESSAGES;
            List<AiChatMessage> pending = new ArrayList<>();
            for (int i = 0; i < keepFrom; i++) {
                AiChatMessage m = all.get(i);
                if (m.getId() != null && m.getId() > lastCompressedId) {
                    pending.add(m);
                }
            }
            if (pending.size() < 2) {
                return false;
            }

            String newSummary = summarize(existing == null ? null : existing.getSummary(), pending);
            if (newSummary == null || newSummary.isBlank()) {
                log.warn("会话 {} 压缩失败：模型未返回摘要", chatId);
                return false;
            }

            long boundaryId = pending.get(pending.size() - 1).getId();
            saveSummary(chatId, newSummary, boundaryId,
                    (existing == null || existing.getCompressedCount() == null ? 0 : existing.getCompressedCount())
                            + pending.size());
            log.info("会话 {} 压缩完成：本次压缩 {} 条，累计 {} 条，摘要 {} 字，边界消息ID={}",
                    chatId, pending.size(),
                    (existing == null || existing.getCompressedCount() == null ? 0 : existing.getCompressedCount())
                            + pending.size(),
                    newSummary.length(), boundaryId);
            return true;
        } catch (Exception e) {
            // 压缩失败不能让正常聊天挂掉，降级为"没有摘要，只带最近原文"
            log.warn("会话 {} 压缩异常，降级为原始截断策略: {}", chatId, e.getMessage());
            return false;
        } finally {
            compressing.remove(chatId);
        }
    }

    /**
     * 读取某个会话的摘要文本（无摘要返回 null）
     */
    public String getSummaryText(Long userId, String chatId) {
        if (!owns(userId, chatId)) {
            return null;
        }
        AiChatSummary s = getSummaryEntity(chatId);
        return s == null ? null : s.getSummary();
    }

    /**
     * 把摘要包装成可直接拼进 system prompt 的文本块（无摘要返回空串）
     */
    public String buildSummaryBlock(Long userId, String chatId) {
        String text = getSummaryText(userId, chatId);
        if (text == null || text.isBlank()) {
            return "";
        }
        return "\n\n【历史对话摘要】（这是本次会话较早内容的提炼，回答追问时请与之一致，不要与之矛盾）\n" + text;
    }

    /**
     * 取本次要带给模型的原文消息：已压缩区间之后的消息，最多 maxCount 条（按时间正序）
     */
    public List<ChatMessage> contextWindow(Long userId, String chatId, int maxCount) {
        if (!owns(userId, chatId)) {
            return List.of();
        }
        AiChatSummary s = getSummaryEntity(chatId);
        long lastCompressedId = s == null || s.getLastMessageId() == null ? 0L : s.getLastMessageId();
        List<AiChatMessage> msgs = messageMapper.selectList(new LambdaQueryWrapper<AiChatMessage>()
                .eq(AiChatMessage::getConversationId, chatId)
                .gt(AiChatMessage::getId, lastCompressedId)
                .orderByAsc(AiChatMessage::getCreateTime)
                .orderByAsc(AiChatMessage::getId));
        int from = Math.max(0, msgs.size() - maxCount);
        List<ChatMessage> result = new ArrayList<>();
        for (int i = from; i < msgs.size(); i++) {
            AiChatMessage m = msgs.get(i);
            result.add(new ChatMessage(m.getRole(), m.getContent()));
        }
        return result;
    }

    /**
     * 供调试/前端展示：返回摘要与已压缩条数
     */
    public AiChatSummary getSummary(Long userId, String chatId) {
        return owns(userId, chatId) ? getSummaryEntity(chatId) : null;
    }

    /**
     * 删除会话摘要（会话被删除时同步清理，避免残留）
     */
    public void deleteSummary(String chatId) {
        if (chatId != null && !chatId.isBlank()) {
            summaryMapper.deleteById(chatId);
        }
    }

    // ------------------------------------------------------------------ 内部方法

    private boolean owns(Long userId, String chatId) {
        Long count = conversationMapper.selectCount(new LambdaQueryWrapper<AiChatConversation>()
                .eq(AiChatConversation::getId, chatId)
                .eq(AiChatConversation::getUserId, userId == null ? 0L : userId));
        return count != null && count > 0;
    }

    private List<AiChatMessage> listMessages(String chatId) {
        return messageMapper.selectList(new LambdaQueryWrapper<AiChatMessage>()
                .eq(AiChatMessage::getConversationId, chatId)
                .orderByAsc(AiChatMessage::getCreateTime)
                .orderByAsc(AiChatMessage::getId));
    }

    private AiChatSummary getSummaryEntity(String chatId) {
        return summaryMapper.selectById(chatId);
    }

    private void saveSummary(String chatId, String summary, long lastMessageId, int compressedCount) {
        AiChatSummary entity = new AiChatSummary();
        entity.setConversationId(chatId);
        entity.setSummary(summary);
        entity.setLastMessageId(lastMessageId);
        entity.setCompressedCount(compressedCount);
        entity.setUpdateTime(new Date());
        if (summaryMapper.selectById(chatId) == null) {
            summaryMapper.insert(entity);
        } else {
            summaryMapper.updateById(entity);
        }
    }

    /**
     * 调用大模型生成摘要：历史摘要 + 新片段 → 新摘要
     */
    private String summarize(String oldSummary, List<AiChatMessage> pending) {
        StringBuilder transcript = new StringBuilder();
        int total = 0;
        for (AiChatMessage m : pending) {
            String content = m.getContent() == null ? "" : m.getContent().trim();
            if (content.length() > MESSAGE_TRUNCATE) {
                content = content.substring(0, MESSAGE_TRUNCATE) + "…";
            }
            String line = ("user".equals(m.getRole()) ? "用户：" : "小智：") + content + "\n";
            if (total + line.length() > 6000) {
                break;
            }
            transcript.append(line);
            total += line.length();
        }
        String userPrompt = "【历史摘要】\n" + (oldSummary == null || oldSummary.isBlank() ? "（无）" : oldSummary)
                + "\n\n【新的对话片段】\n" + transcript;

        String text = summaryClient.prompt()
                .system(SUMMARY_SYSTEM_PROMPT)
                .user(userPrompt)
                .options(DeepSeekChatOptions.builder()
                        .model("deepseek-chat")
                        .temperature(0.2)
                        .maxTokens(600)
                        .build())
                .call()
                .content();
        if (text == null) {
            return null;
        }
        text = text.trim();
        if (text.length() > SUMMARY_MAX_CHARS) {
            text = text.substring(0, SUMMARY_MAX_CHARS);
            int cut = Math.max(text.lastIndexOf('。'), text.lastIndexOf('；'));
            if (cut > SUMMARY_MAX_CHARS / 2) {
                text = text.substring(0, cut + 1);
            }
        }
        return text;
    }
}
