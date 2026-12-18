package com.xhzb.ai.dify.domain.vo;

import lombok.Data;

/**
 * Dify 会话历史消息
 *
 * @author xhzb
 */
@Data
public class DifyMessageVo {

    /** 消息ID */
    private String id;

    /** 所属会话ID */
    private String conversationId;

    /** 用户提问 */
    private String query;

    /** 智能体回答（可能包含 <think> 思考过程，前端展示前需过滤） */
    private String answer;

    /** 消息状态：normal / error */
    private String status;

    /** 错误信息（status 为 error 时存在） */
    private String error;

    /** 创建时间（秒级时间戳） */
    private Long createdAt;
}
