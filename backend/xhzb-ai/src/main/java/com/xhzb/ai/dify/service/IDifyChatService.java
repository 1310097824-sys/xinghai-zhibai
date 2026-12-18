package com.xhzb.ai.dify.service;

import com.xhzb.ai.dify.domain.dto.DifyChatDto;
import com.xhzb.ai.dify.domain.vo.DifyConversationVo;
import com.xhzb.ai.dify.domain.vo.DifyMessageVo;
import com.xhzb.ai.dify.domain.vo.DifyPageVo;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * Dify 智能体对话服务
 *
 * 每个方法对应 Dify 的一个同名接口：
 * - 发送对话消息      POST /chat-messages（response_mode=streaming）
 * - 获取会话列表      GET  /conversations
 * - 获取会话历史消息  GET  /messages
 * - 删除会话          DELETE /conversations/{conversation_id}
 *
 * @author xhzb
 */
public interface IDifyChatService {

    /**
     * 发送对话消息（流式输出）
     *
     * 直接把 Dify 的 SSE 数据透传给前端，前端按 answer 字段持续渲染。
     *
     * @param dto      对话入参
     * @param response 当前 HTTP 响应，用于持续写出流式数据
     */
    void streamChat(DifyChatDto dto, HttpServletResponse response) throws IOException;

    /**
     * 获取会话列表
     *
     * @param user   终端用户标识（为空则按当前登录用户生成）
     * @param lastId 上一页最后一条会话ID，用于翻页
     * @param limit  每页条数
     */
    DifyPageVo<DifyConversationVo> listConversations(String user, String lastId, Integer limit);

    /**
     * 获取会话历史消息
     *
     * @param conversationId 会话ID
     * @param user           终端用户标识
     * @param firstId        当前页第一条消息ID，用于翻页
     * @param limit          每页条数
     */
    DifyPageVo<DifyMessageVo> listMessages(String conversationId, String user, String firstId, Integer limit);

    /**
     * 删除会话
     *
     * @param conversationId 会话ID
     * @param user           终端用户标识
     */
    void deleteConversation(String conversationId, String user);
}
