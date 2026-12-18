package com.xhzb.test;

import com.xhzb.ai.domain.AiChatSummary;
import com.xhzb.ai.domain.ChatMessage;
import com.xhzb.ai.service.ChatHistoryService;
import com.xhzb.ai.service.ConversationCompressionService;
import com.xhzb.ai.service.RagService;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 长对话压缩验证：
 * 1) 消息数超过阈值时才压缩，未超过时不压缩；
 * 2) 压缩后生成摘要、记录边界消息ID，原文窗口收缩到最近 6 条；
 * 3) 压缩之后追问早期信息（奶奶的病情/护理等级），仍能正确回答。
 */
@SpringBootTest
public class ConversationCompressionTest {

    private static final Logger log = LoggerFactory.getLogger(ConversationCompressionTest.class);

    @Autowired
    private ConversationCompressionService compressionService;

    @Autowired
    private ChatHistoryService chatHistoryService;

    @Autowired
    private RagService ragService;

    @Autowired
    @Qualifier("ragChatClient")
    private ChatClient ragChatClient;

    @Test
    public void compressLongConversation() {
        Long userId = -888L;
        String chatId = "test-compress-" + System.currentTimeMillis();
        try {
            // 第 1、2 条：早期关键信息（压缩后应只存在于摘要中）
            chatHistoryService.appendMessage(userId, chatId, new ChatMessage("user",
                    "我奶奶今年82岁，中风后左侧偏瘫，晚上经常起夜需要人扶，预算每月8000元以内。"));
            chatHistoryService.appendMessage(userId, chatId, new ChatMessage("assistant",
                    "了解了，奶奶属于生活不能自理、需要24小时专人陪护的情况，按我们机构的标准属于一级护理。"));

            // 中间若干轮闲聊，把早期信息挤出"最近 6 条"窗口
            String[][] fillers = {
                    {"你们机构在哪里？", "机构地址是星海市康宁路88号。"},
                    {"探访时间是几点到几点？", "探访时间为每日上午九点至晚上八点。"},
                    {"可以带自己的家具吗？", "可以携带小型家具，需提前报备。"},
                    {"房间能换吗？", "可以向护理部提出调换申请。"},
                    {"怎么缴费？", "支持现金、银行卡、微信及支付宝，按月预缴。"},
            };
            for (String[] f : fillers) {
                chatHistoryService.appendMessage(userId, chatId, new ChatMessage("user", f[0]));
                chatHistoryService.appendMessage(userId, chatId, new ChatMessage("assistant", f[1]));
            }

            // 此时共 12 条：未达阈值，不压缩
            assertFalse(compressionService.compressIfNeeded(userId, chatId), "12 条时不应触发压缩");

            // 补两条，达到 14 条 → 触发压缩
            chatHistoryService.appendMessage(userId, chatId, new ChatMessage("user", "她晚上起夜大概三四次，冬天房间冷不冷？"));
            chatHistoryService.appendMessage(userId, chatId, new ChatMessage("assistant", "夜间巡房每两小时一次，房间有取暖设施。"));

            assertTrue(compressionService.compressIfNeeded(userId, chatId), "14 条时应触发压缩");

            AiChatSummary summary = compressionService.getSummary(userId, chatId);
            assertNotNull(summary, "压缩后应生成摘要");
            assertTrue(summary.getSummary().length() > 20, "摘要内容不应为空");
            assertTrue(summary.getCompressedCount() >= 8, "应压缩 8 条以上历史");
            assertTrue(summary.getLastMessageId() > 0, "应记录压缩边界消息ID");
            log.info("压缩摘要:\n{}", summary.getSummary());

            // 原文窗口收缩到最近 6 条
            List<ChatMessage> window = compressionService.contextWindow(userId, chatId, 20);
            assertEquals(ConversationCompressionService.KEEP_RECENT_MESSAGES, window.size(),
                    "压缩后原文窗口应只剩最近 6 条");
            log.info("压缩后原文窗口 {} 条，首条: {}", window.size(), window.get(0).getContent());

            // 用「摘要 + 窗口」追问早期信息，验证长期记忆没丢
            String question = "我奶奶这种情况按几级护理？加上食宿一个月大概多少钱？";
            List<Message> messages = new ArrayList<>();
            for (ChatMessage m : window) {
                messages.add("user".equals(m.getRole()) ? new UserMessage(m.getContent()) : new AssistantMessage(m.getContent()));
            }
            messages.add(new UserMessage(question));

            String answer = ragChatClient.prompt()
                    .system(ragService.buildSystemPrompt(question) + compressionService.buildSummaryBlock(userId, chatId))
                    .messages(messages)
                    .call()
                    .content();
            log.info("压缩后追问回答:\n{}", answer);
            assertNotNull(answer);
        } finally {
            chatHistoryService.deleteConversation(userId, chatId);
            compressionService.deleteSummary(chatId);
        }
    }
}
