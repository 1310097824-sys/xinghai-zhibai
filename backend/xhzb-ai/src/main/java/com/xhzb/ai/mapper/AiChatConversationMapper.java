package com.xhzb.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xhzb.ai.domain.AiChatConversation;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 聊天会话 Mapper
 */
@Mapper
public interface AiChatConversationMapper extends BaseMapper<AiChatConversation> {
}
