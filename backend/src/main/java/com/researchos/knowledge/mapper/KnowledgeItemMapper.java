package com.researchos.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.knowledge.KnowledgeItem;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识条目 Mapper。
 */
@Mapper
public interface KnowledgeItemMapper extends BaseMapper<KnowledgeItem> {
}
