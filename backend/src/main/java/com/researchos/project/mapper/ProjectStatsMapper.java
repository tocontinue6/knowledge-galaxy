package com.researchos.project.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 项目维度计数。用于项目概览，不建冗余计数列，按需统计。
 */
@Mapper
public interface ProjectStatsMapper {

    @Select("SELECT COUNT(*) FROM biz_file WHERE project_id = #{projectId} AND deleted = 0")
    long countFiles(@Param("projectId") Long projectId);

    @Select("SELECT COUNT(*) FROM biz_project_paper WHERE project_id = #{projectId} AND deleted = 0")
    long countPapers(@Param("projectId") Long projectId);

    @Select("SELECT COUNT(*) FROM biz_knowledge_item WHERE project_id = #{projectId} AND deleted = 0")
    long countKnowledge(@Param("projectId") Long projectId);

    @Select("SELECT COUNT(*) FROM biz_conversation WHERE project_id = #{projectId} AND deleted = 0")
    long countConversations(@Param("projectId") Long projectId);

    @Select("SELECT COUNT(*) FROM biz_task WHERE project_id = #{projectId} AND deleted = 0 "
            + "AND status IN ('PENDING', 'RUNNING')")
    long countPendingTasks(@Param("projectId") Long projectId);
}
