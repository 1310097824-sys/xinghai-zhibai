package com.xhzb.nursing.mapper;

import java.util.List;
import com.xhzb.nursing.domain.KnowledgeBase;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库Mapper接口
 *
 * @author ruoyi
 * @date 2026-12-02
 */
@Mapper
public interface KnowledgeBaseMapper extends BaseMapper<KnowledgeBase>
{
    /**
     * 查询知识库
     *
     * @param id 知识库主键
     * @return 知识库
     */
    public KnowledgeBase selectKnowledgeBaseById(Long id);

    /**
     * 查询知识库列表
     *
     * @param knowledgeBase 知识库
     * @return 知识库集合
     */
    public List<KnowledgeBase> selectKnowledgeBaseList(KnowledgeBase knowledgeBase);
}
