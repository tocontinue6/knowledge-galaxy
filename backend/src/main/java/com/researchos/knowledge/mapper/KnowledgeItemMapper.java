package com.researchos.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.knowledge.KnowledgeItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 知识条目 Mapper。
 */
@Mapper
public interface KnowledgeItemMapper extends BaseMapper<KnowledgeItem> {

    /** 同事务自增投影版本，作为 Outbox 事件 aggregateVersion 的唯一来源 */
    @Update("UPDATE biz_knowledge_item SET projection_version = projection_version + 1 WHERE id = #{id}")
    int incrementProjectionVersion(@Param("id") Long id);

    @Select("SELECT projection_version FROM biz_knowledge_item WHERE id = #{id}")
    Long selectProjectionVersion(@Param("id") Long id);
}
