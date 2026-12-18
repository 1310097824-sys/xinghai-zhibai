package com.xhzb.ai.dify.controller;

import com.xhzb.ai.dify.domain.dto.DifyChatDto;
import com.xhzb.ai.dify.service.IDifyChatService;
import com.xhzb.common.core.controller.BaseController;
import com.xhzb.common.core.domain.AjaxResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Dify-AI 智能体对话接口
 *
 * 全部接口在 SecurityConfig 中放行（/ai/dify/**），内部每个方法都调用 Dify 的同名接口：
 * - 发送对话消息      POST   /ai/dify/chat
 * - 获取会话列表      GET    /ai/dify/conversations
 * - 获取会话历史消息  GET    /ai/dify/messages
 * - 删除会话          DELETE /ai/dify/conversations/{conversationId}
 *
 * @author xhzb
 */
@RestController
@RequestMapping("/ai/dify")
@Tag(name = "Dify-AI对话接口")
public class DifyChatController extends BaseController {

    private static final Logger log = LoggerFactory.getLogger(DifyChatController.class);

    @Autowired
    private IDifyChatService difyChatService;

    /**
     * 发送对话消息（SSE 流式输出）
     *
     * 直接把 Dify 的 SSE 数据流透传给前端，前端按 data 中的 answer 字段持续渲染。
     * conversationId 为空表示新会话，Dify 会在流式数据中返回新的 conversation_id。
     */
    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "发送对话消息（流式输出）")
    public void chat(@RequestBody DifyChatDto dto, HttpServletResponse response) throws IOException {
        log.info("[Dify-AI] 收到发送对话消息请求, query={}, conversationId={}",
                dto == null ? null : dto.getQuery(), dto == null ? null : dto.getConversationId());
        difyChatService.streamChat(dto, response);
    }

    /**
     * 获取会话列表
     */
    @GetMapping("/conversations")
    @Operation(summary = "获取会话列表")
    public AjaxResult conversations(@RequestParam(value = "lastId", required = false) String lastId,
                                    @RequestParam(value = "limit", required = false, defaultValue = "20") Integer limit,
                                    @RequestParam(value = "user", required = false) String user) {
        log.info("[Dify-AI] 收到获取会话列表请求, lastId={}, limit={}, user={}", lastId, limit, user);
        return success(difyChatService.listConversations(user, lastId, limit));
    }

    /**
     * 获取会话历史消息
     */
    @GetMapping("/messages")
    @Operation(summary = "获取会话历史消息")
    public AjaxResult messages(@RequestParam("conversationId") String conversationId,
                               @RequestParam(value = "firstId", required = false) String firstId,
                               @RequestParam(value = "limit", required = false, defaultValue = "20") Integer limit,
                               @RequestParam(value = "user", required = false) String user) {
        log.info("[Dify-AI] 收到获取会话历史消息请求, conversationId={}, firstId={}, limit={}", conversationId, firstId, limit);
        return success(difyChatService.listMessages(conversationId, user, firstId, limit));
    }

    /**
     * 删除会话
     */
    @DeleteMapping("/conversations/{conversationId}")
    @Operation(summary = "删除会话")
    public AjaxResult deleteConversation(@PathVariable("conversationId") String conversationId,
                                         @RequestParam(value = "user", required = false) String user) {
        log.info("[Dify-AI] 收到删除会话请求, conversationId={}", conversationId);
        difyChatService.deleteConversation(conversationId, user);
        return success();
    }
}
