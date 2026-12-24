package com.researchos.dashboard.mapper;

import com.researchos.dashboard.dto.DashboardSummaryResponse;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 仪表盘（科研工作台）统计。所有统计都经项目归属过滤，避免跨用户泄漏；
 * 项目详情、阅读分布与资源分布使用批量聚合查询，避免逐项目 N+1。
 */
@Mapper
public interface DashboardMapper {

    @Select("SELECT COUNT(*) FROM biz_project WHERE user_id = #{userId} AND deleted = 0 AND status <> 'ARCHIVED'")
    long countProjects(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM biz_project WHERE user_id = #{userId} AND deleted = 0 AND status = 'ARCHIVED'")
    long countArchivedProjects(@Param("userId") Long userId);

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

    /** 待确认的知识关系：草稿图谱中待确认的关系 + 正式图谱中人工标记待确认的关系 */
    @Select("SELECT "
            + "(SELECT COUNT(*) FROM biz_paper_graph_relation r "
            + "JOIN biz_paper_graph_draft d ON d.id = r.draft_id AND d.deleted = 0 "
            + "JOIN biz_project p ON p.id = r.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND r.deleted = 0 AND r.needs_confirmation = 1 "
            + "AND d.status = 'DRAFT' AND d.approved_formal_id IS NULL) "
            + "+ "
            + "(SELECT COUNT(*) FROM biz_paper_graph_formal_relation fr "
            + "JOIN biz_paper_graph_formal f ON f.id = fr.formal_id AND f.deleted = 0 "
            + "JOIN biz_project p ON p.id = fr.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND fr.deleted = 0 AND fr.needs_confirmation = 1)")
    long countPendingRelations(@Param("userId") Long userId);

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

    /** 全量文献阅读状态分布（按用户全部项目） */
    @Select("SELECT pp.reading_status AS status, COUNT(*) AS count "
            + "FROM biz_project_paper pp "
            + "JOIN biz_project p ON p.id = pp.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND pp.deleted = 0 "
            + "GROUP BY pp.reading_status")
    List<DashboardSummaryResponse.StatusCount> listReadingStatusCounts(@Param("userId") Long userId);

    /** 全量知识审核状态分布（按用户全部项目） */
    @Select("SELECT k.review_status AS status, COUNT(*) AS count "
            + "FROM biz_knowledge_item k "
            + "JOIN biz_project p ON p.id = k.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND k.deleted = 0 "
            + "GROUP BY k.review_status")
    List<DashboardSummaryResponse.StatusCount> listKnowledgeReviewCounts(@Param("userId") Long userId);

    /** 系统任务状态分布（按用户全部任务） */
    @Select("SELECT status, COUNT(*) AS count FROM biz_task "
            + "WHERE user_id = #{userId} AND deleted = 0 GROUP BY status")
    List<DashboardSummaryResponse.StatusCount> listTaskStatusCounts(@Param("userId") Long userId);

    /** 最近访问的项目基础信息：按最近更新时间倒序取前 N 条 */
    @Select("SELECT id, name, status, updated_at FROM biz_project "
            + "WHERE user_id = #{userId} AND deleted = 0 ORDER BY updated_at DESC LIMIT #{limit}")
    List<DashboardSummaryResponse.ProjectItem> listRecentProjectRows(@Param("userId") Long userId,
                                                                     @Param("limit") int limit);

    @Select("<script>"
            + "SELECT project_id AS projectId, COUNT(*) AS count FROM biz_project_paper "
            + "WHERE deleted = 0 AND project_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY project_id"
            + "</script>")
    List<DashboardSummaryResponse.ProjectCount> countPapersByProjects(@Param("ids") List<Long> ids);

    @Select("<script>"
            + "SELECT project_id AS projectId, COUNT(*) AS count FROM biz_knowledge_item "
            + "WHERE deleted = 0 AND project_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY project_id"
            + "</script>")
    List<DashboardSummaryResponse.ProjectCount> countKnowledgeByProjects(@Param("ids") List<Long> ids);

    @Select("<script>"
            + "SELECT project_id AS projectId, reading_status AS status, COUNT(*) AS count "
            + "FROM biz_project_paper WHERE deleted = 0 AND project_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY project_id, reading_status"
            + "</script>")
    List<DashboardSummaryResponse.ProjectStatusCount> countReadingStatusByProjects(
            @Param("ids") List<Long> ids);

    /** 每个项目最近一次有页码记录的阅读进度（MySQL 8 窗口函数，避免逐项目查询） */
    @Select("<script>"
            + "SELECT project_id, paper_id, title, last_read_page, page_count, updated_at FROM ("
            + "SELECT pp.project_id, pp.paper_id, p.title, pp.last_read_page, p.page_count, pp.updated_at, "
            + "ROW_NUMBER() OVER (PARTITION BY pp.project_id ORDER BY pp.updated_at DESC, pp.id DESC) AS rn "
            + "FROM biz_project_paper pp "
            + "JOIN biz_paper p ON p.id = pp.paper_id AND p.deleted = 0 "
            + "WHERE pp.deleted = 0 AND pp.last_read_page IS NOT NULL AND pp.project_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + ") latest WHERE rn = 1"
            + "</script>")
    List<DashboardSummaryResponse.ReadingProgressItem> findLatestReadingsByProjects(
            @Param("ids") List<Long> ids);

    /** 科研资源分布：各项目文献与知识数量，按资源规模倒序取前 N 条 */
    @Select("SELECT p.id AS projectId, p.name AS name, "
            + "(SELECT COUNT(*) FROM biz_project_paper pp WHERE pp.project_id = p.id AND pp.deleted = 0) AS paperCount, "
            + "(SELECT COUNT(*) FROM biz_knowledge_item k WHERE k.project_id = p.id AND k.deleted = 0) AS knowledgeCount "
            + "FROM biz_project p WHERE p.user_id = #{userId} AND p.deleted = 0 "
            + "ORDER BY paperCount DESC, knowledgeCount DESC, p.updated_at DESC LIMIT #{limit}")
    List<DashboardSummaryResponse.ResourceItem> listResourceDistribution(@Param("userId") Long userId,
                                                                        @Param("limit") int limit);

    /** 需要用户关注的系统任务：执行中/等待执行，或近 7 天失败的任务 */
    @Select("SELECT t.id AS id, t.project_id AS projectId, p.name AS projectName, "
            + "t.task_type AS taskType, t.business_id AS businessId, t.status AS status, "
            + "t.progress AS progress, t.error_message AS errorMessage, "
            + "t.created_at AS createdAt, t.updated_at AS updatedAt "
            + "FROM biz_task t LEFT JOIN biz_project p ON p.id = t.project_id AND p.deleted = 0 "
            + "WHERE t.user_id = #{userId} AND t.deleted = 0 "
            + "AND (t.status IN ('RUNNING', 'PENDING') "
            + "OR (t.status = 'FAILED' AND t.updated_at >= DATE_SUB(NOW(), INTERVAL 7 DAY))) "
            + "ORDER BY FIELD(t.status, 'RUNNING', 'PENDING', 'FAILED'), t.updated_at DESC LIMIT #{limit}")
    List<DashboardSummaryResponse.ImportantTaskItem> listImportantTasks(@Param("userId") Long userId,
                                                                       @Param("limit") int limit);

    @Select("SELECT DATE(created_at) AS day, COUNT(*) AS count FROM biz_project "
            + "WHERE user_id = #{userId} AND deleted = 0 AND created_at >= #{start} "
            + "GROUP BY DATE(created_at)")
    List<DashboardSummaryResponse.DayCount> countProjectAddsByDay(@Param("userId") Long userId,
                                                                  @Param("start") LocalDateTime start);

    @Select("SELECT DATE(pp.created_at) AS day, COUNT(*) AS count FROM biz_project_paper pp "
            + "JOIN biz_project p ON p.id = pp.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND pp.deleted = 0 AND pp.created_at >= #{start} "
            + "GROUP BY DATE(pp.created_at)")
    List<DashboardSummaryResponse.DayCount> countPaperAddsByDay(@Param("userId") Long userId,
                                                                @Param("start") LocalDateTime start);

    @Select("SELECT DATE(k.created_at) AS day, COUNT(*) AS count FROM biz_knowledge_item k "
            + "JOIN biz_project p ON p.id = k.project_id AND p.deleted = 0 "
            + "WHERE p.user_id = #{userId} AND k.deleted = 0 AND k.created_at >= #{start} "
            + "GROUP BY DATE(k.created_at)")
    List<DashboardSummaryResponse.DayCount> countKnowledgeAddsByDay(@Param("userId") Long userId,
                                                                    @Param("start") LocalDateTime start);
}
