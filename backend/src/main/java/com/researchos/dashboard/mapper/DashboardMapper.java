package com.researchos.dashboard.mapper;

import com.researchos.dashboard.dto.DashboardSummaryResponse;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 仪表盘统计。所有统计都经项目归属过滤，避免跨用户泄漏。
 */
@Mapper
public interface DashboardMapper {

    @Select("SELECT COUNT(*) FROM biz_project WHERE user_id = #{userId} AND deleted = 0 AND status <> 'ARCHIVED'")
    long countProjects(@Param("userId") Long userId);

    @Select("SELECT COUNT(DISTINCT pp.paper_id) FROM biz_project_paper pp "
            + "JOIN biz_project p ON p.id = pp.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND pp.deleted = 0")
    long countPapers(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM biz_knowledge_item k "
            + "JOIN biz_project p ON p.id = k.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND k.deleted = 0")
    long countKnowledge(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM biz_knowledge_item k "
            + "JOIN biz_project p ON p.id = k.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND k.deleted = 0 AND k.review_status = 'PENDING'")
    long countPendingKnowledge(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM biz_task WHERE user_id = #{userId} AND deleted = 0 "
            + "AND status IN ('PENDING', 'RUNNING')")
    long countRunningTasks(@Param("userId") Long userId);

    @Select("SELECT id, CONCAT(task_type, ' #', IFNULL(business_id, 0)) AS title, status, created_at "
            + "FROM biz_task WHERE user_id = #{userId} AND deleted = 0 "
            + "AND status IN ('PENDING', 'RUNNING') ORDER BY created_at DESC LIMIT 5")
    List<DashboardSummaryResponse.TaskItem> listPendingTasks(@Param("userId") Long userId);

    @Select("SELECT pp.paper_id, pp.project_id, p.title, pp.last_read_page, p.page_count, pp.updated_at "
            + "FROM biz_project_paper pp "
            + "JOIN biz_paper p ON p.id = pp.paper_id AND p.deleted = 0 "
            + "JOIN biz_project pr ON pr.id = pp.project_id AND pr.deleted = 0 "
            + "WHERE pr.user_id = #{userId} AND pp.deleted = 0 AND pp.last_read_page IS NOT NULL "
            + "ORDER BY pp.updated_at DESC LIMIT 1")
    DashboardSummaryResponse.ReadingProgressItem findLastReading(@Param("userId") Long userId);
}
