package com.xhzb.ai.dify.domain.vo;

import lombok.Data;

/**
 * Dify 会话信息
 *
 * @author xhzb
 */
@Data
public class DifyConversationVo {

    /** 会话ID（Dify 生成的 UUID） */
    private String id;

    /** 会话名称（Dify 默认取第一条提问） */
    private String name;

    /** 会话状态：normal / archived */
    private String status;

    /** 开场白 */
    private String introduction;

    /** 创建时间（秒级时间戳） */
    private Long createdAt;

    /** 更新时间（秒级时间戳） */
    private Long updatedAt;
}
