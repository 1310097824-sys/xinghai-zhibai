package com.xhzb.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xhzb.ai.domain.AiChatSummary;
import org.apache.ibatis.annotations.Mapper;

/**
 * 会话摘要 Mapper
 */
@Mapper
public interface AiChatSummaryMapper extends BaseMapper<AiChatSummary> {
}
