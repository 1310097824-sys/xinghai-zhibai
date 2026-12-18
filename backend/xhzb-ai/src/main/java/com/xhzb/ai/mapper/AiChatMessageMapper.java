package com.xhzb.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xhzb.ai.domain.AiChatMessage;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 聊天消息 Mapper
 */
@Mapper
public interface AiChatMessageMapper extends BaseMapper<AiChatMessage> {
}
