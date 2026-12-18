package com.xhzb.ai.dify.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * Dify 分页数据结构（会话列表、历史消息共用）
 *
 * @param <T> 列表元素类型
 * @author xhzb
 */
@Data
public class DifyPageVo<T> {

    /** 本次返回条数 */
    private Long limit;

    /** 是否还有更多数据 */
    private Boolean hasMore;

    /** 数据列表 */
    private List<T> data;
}
