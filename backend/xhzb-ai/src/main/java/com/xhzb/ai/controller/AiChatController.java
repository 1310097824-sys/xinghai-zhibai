package com.xhzb.ai.controller;

import com.xhzb.ai.config.DeepSeekChatConfig;
import com.xhzb.ai.domain.AiChatSummary;
import com.xhzb.ai.domain.ChatConversation;
import com.xhzb.ai.domain.ChatMessage;
import com.xhzb.ai.service.ChatHistoryService;
import com.xhzb.ai.service.ConversationCompressionService;
import com.xhzb.ai.service.RagService;
import com.xhzb.common.core.domain.AjaxResult;
import com.xhzb.common.utils.SecurityUtils;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 小智智能聊天接口
 *
 * - 对话记忆：把历史消息以标准 Message 列表传给大模型
 * - 会话压缩：长对话把早期内容压成摘要，摘要走 system prompt，原话只带最近若干条
 * - 工具调用：deepSeekChatClient 已注册护理项目查询工具
 * - 对话隔离：所有历史按 userId + chatId 隔离
 */
@RestController
@RequestMapping("/ai")
public class AiChatController {

    /** 最多携带的历史消息条数（压缩后窗口内的上限） */
    private static final int MAX_HISTORY = 20;

    private final ChatClient deepSeekChatClient;
    private final ChatClient ragChatClient;
    private final ChatHistoryService chatHistoryService;
    private final RagService ragService;
    private final ConversationCompressionService compressionService;

    public AiChatController(@Qualifier("deepSeekChatClient") ChatClient deepSeekChatClient,
                            @Qualifier("ragChatClient") ChatClient ragChatClient,
                            ChatHistoryService chatHistoryService,
                            RagService ragService,
                            ConversationCompressionService compressionService) {
        this.deepSeekChatClient = deepSeekChatClient;
        this.ragChatClient = ragChatClient;
        this.chatHistoryService = chatHistoryService;
        this.ragService = ragService;
        this.compressionService = compressionService;
    }

    /**
     * 安全获取用户ID：未登录时返回 0L（/ai/chat 是 permitAll 接口）
     */
    private Long getSafeUserId() {
        try {
            Long id = SecurityUtils.getUserId();
            return id == null ? 0L : id;
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 流式聊天：POST /ai/chat?prompt=xxx&chatId=xxx
     * 返回纯文本流，响应头 X-Chat-Id 带回会话ID
     */
    @PostMapping(value = "/chat", produces = MediaType.TEXT_PLAIN_VALUE + ";charset=UTF-8")
    public ResponseEntity<Flux<String>> chat(@RequestParam("prompt") String prompt,
                                              @RequestParam(value = "chatId", required = false) String chatId) {
        final Long userId = getSafeUserId();
        // 无 chatId 则新建
        final String finalChatId = (chatId == null || chatId.isBlank() || "null".equals(chatId))
                ? UUID.randomUUID().toString() : chatId;

        // 先把本次提问写入历史（buildMessages 读取历史时不含本次）
        chatHistoryService.appendMessage(userId, finalChatId, new ChatMessage("user", prompt));
        // 构建对话记忆：历史消息 + 本次提问（长对话会自动压缩早期内容为摘要）
        List<Message> messages = buildMessages(userId, finalChatId, prompt);
        String summaryBlock = compressionService.buildSummaryBlock(userId, finalChatId);

        Flux<String> answerFlux = deepSeekChatClient.prompt()
                .system(DeepSeekChatConfig.XIAOZHI_SYSTEM_PROMPT + summaryBlock)
                .messages(messages)
                .stream()
                .content();

        // 累积完整回复，流结束后写入助手消息到历史
        StringBuilder fullAnswer = new StringBuilder();
        Flux<String> finalFlux = answerFlux.doOnNext(fullAnswer::append)
                .doOnComplete(() -> {
                    if (fullAnswer.length() > 0) {
                        chatHistoryService.appendMessage(userId, finalChatId,
                                new ChatMessage("assistant", fullAnswer.toString()));
                    }
                })
                .onErrorContinue((throwable, o) -> {
                    // 工具调用或模型出错时不阻断流，记录后继续
                    org.slf4j.LoggerFactory.getLogger(AiChatController.class)
                            .warn("小智回复流异常: {}", throwable.getMessage());
                });

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_PLAIN_VALUE + ";charset=UTF-8");
        headers.set("X-Chat-Id", finalChatId);
        return new ResponseEntity<>(finalFlux, headers, 200);
    }

    /**
     * RAG 流式问答：POST /ai/rag-chat?prompt=xxx&chatId=xxx
     *
     * 流程：先从 Redis 向量库检索相关文档 → 拼成知识库上下文 → 动态注入 system prompt
     *      → 交给大模型生成答案。历史记忆、会话隔离与普通聊天一致。
     */
    @PostMapping(value = "/rag-chat", produces = MediaType.TEXT_PLAIN_VALUE + ";charset=UTF-8")
    public ResponseEntity<Flux<String>> ragChat(@RequestParam("prompt") String prompt,
                                                 @RequestParam(value = "chatId", required = false) String chatId) {
        final Long userId = getSafeUserId();
        final String finalChatId = (chatId == null || chatId.isBlank() || "null".equals(chatId))
                ? UUID.randomUUID().toString() : chatId;

        // 先写入本次提问到历史
        chatHistoryService.appendMessage(userId, finalChatId, new ChatMessage("user", prompt));
        List<Message> messages = buildMessages(userId, finalChatId, prompt);

        // 构建 RAG 系统提示词：小智人设 + 本次检索到的知识库上下文 + 历史会话摘要
        String systemPrompt = ragService.buildSystemPrompt(prompt)
                + compressionService.buildSummaryBlock(userId, finalChatId);

        Flux<String> answerFlux = ragChatClient.prompt()
                .system(systemPrompt)
                .messages(messages)
                .stream()
                .content();

        StringBuilder fullAnswer = new StringBuilder();
        Flux<String> finalFlux = answerFlux.doOnNext(fullAnswer::append)
                .doOnComplete(() -> {
                    if (fullAnswer.length() > 0) {
                        chatHistoryService.appendMessage(userId, finalChatId,
                                new ChatMessage("assistant", fullAnswer.toString()));
                    }
                })
                .onErrorContinue((throwable, o) -> {
                    org.slf4j.LoggerFactory.getLogger(AiChatController.class)
                            .warn("RAG 回复流异常: {}", throwable.getMessage());
                });

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_PLAIN_VALUE + ";charset=UTF-8");
        headers.set("X-Chat-Id", finalChatId);
        return new ResponseEntity<>(finalFlux, headers, 200);
    }

    /**
     * 构建带记忆的消息列表：最近原文消息 + 当前提问
     *
     * 长对话在到达阈值时会先把早期内容压成摘要（存入 ai_chat_summary），
     * 摘要通过 system prompt 注入，这里只负责拼"压缩边界之后的原文"。
     */
    private List<Message> buildMessages(Long userId, String chatId, String currentPrompt) {
        // 需要时先压缩：会话消息数超过阈值才真正调用模型，平时直接跳过
        compressionService.compressIfNeeded(userId, chatId);

        List<ChatMessage> history = compressionService.contextWindow(userId, chatId, MAX_HISTORY);
        // 最后一条是刚写入的本次提问，避免和历史重复
        if (!history.isEmpty() && currentPrompt.equals(history.get(history.size() - 1).getContent())) {
            history = history.subList(0, history.size() - 1);
        }

        List<Message> messages = new ArrayList<>(history.size() + 1);
        for (ChatMessage m : history) {
            if ("user".equals(m.getRole())) {
                messages.add(new UserMessage(m.getContent()));
            } else if ("assistant".equals(m.getRole())) {
                messages.add(new AssistantMessage(m.getContent()));
            }
        }
        // 当前提问作为最后一条消息
        messages.add(new UserMessage(currentPrompt));
        return messages;
    }

    /**
     * 获取会话ID列表：GET /ai/history
     */
    @GetMapping("/history")
    public AjaxResult listHistory() {
        Long userId = getSafeUserId();
        return AjaxResult.success(chatHistoryService.listConversations(userId));
    }

    /**
     * 获取会话详情：GET /ai/history/{chatId}
     */
    @GetMapping("/history/{chatId}")
    public AjaxResult historyDetail(@PathVariable("chatId") String chatId) {
        Long userId = getSafeUserId();
        ChatConversation conv = chatHistoryService.getConversation(userId, chatId);
        return AjaxResult.success(conv == null ? List.of() : conv.getMessages());
    }

    /**
     * 查看会话压缩状态：GET /ai/summary/{chatId}
     * 返回摘要文本与已压缩条数，便于确认长对话的记忆是否被正常压缩
     */
    @GetMapping("/summary/{chatId}")
    public AjaxResult summary(@PathVariable("chatId") String chatId) {
        Long userId = getSafeUserId();
        AiChatSummary s = compressionService.getSummary(userId, chatId);
        Map<String, Object> data = new HashMap<>();
        data.put("compressed", s != null);
        data.put("summary", s == null ? "" : s.getSummary());
        data.put("lastMessageId", s == null ? 0L : s.getLastMessageId());
        data.put("compressedCount", s == null ? 0 : s.getCompressedCount());
        data.put("windowMessages", compressionService.contextWindow(userId, chatId, MAX_HISTORY).size());
        return AjaxResult.success(data);
    }

    /**
     * 删除会话：DELETE /ai/history/{chatId}
     */
    @DeleteMapping("/history/{chatId}")
    public AjaxResult deleteHistory(@PathVariable("chatId") String chatId) {
        Long userId = getSafeUserId();
        chatHistoryService.deleteConversation(userId, chatId);
        compressionService.deleteSummary(chatId);
        return AjaxResult.success();
    }
}
