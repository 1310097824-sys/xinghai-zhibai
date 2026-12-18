package com.xhzb.ai.dify.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.Map;

/**
 * Dify 发送对话消息入参
 *
 * @author xhzb
 */
@Data
@Schema(description = "Dify发送对话消息DTO")
public class DifyChatDto {

    /** 用户提问内容 */
    @Schema(title = "用户提问内容")
    private String query;

    /**
     * 会话ID
     * - 新会话传空字符串或不传，由 Dify 生成并在流式响应中返回
     * - 后续追问必须回传上一轮响应中的 conversation_id，否则 Dify 会新开会话
     */
    @Schema(title = "会话ID")
    private String conversationId;

    /** Dify 终端用户标识（不传则由后端按登录用户生成） */
    @Schema(title = "终端用户标识")
    private String user;

    /** 应用自定义输入变量（可选） */
    @Schema(title = "自定义输入变量")
    private Map<String, Object> inputs;
}
