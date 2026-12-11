package com.researchos.agent.usage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.agent.usage.RunUsage;
import com.researchos.agent.usage.dto.UsageModelAggRow;
import com.researchos.agent.usage.dto.UsageProjectAggRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 运行用量 Mapper：只追加；统计查询显式限定用户与时间范围。
 */
@Mapper
public interface RunUsageMapper extends BaseMapper<RunUsage> {

    /** 当月平台模型消耗的 token 总量（用于免费池提示） */
    @Select("SELECT COALESCE(SUM(prompt_tokens + completion_tokens), 0) FROM biz_run_usage "
            + "WHERE user_id = #{userId} AND bill_source = 'PLATFORM' "
            + "AND created_at >= #{from} AND created_at < #{to}")
    Long sumPlatformTokens(@Param("userId") Long userId,
                           @Param("from") LocalDateTime from,
                           @Param("to") LocalDateTime to);

    /** 按模型与计费来源聚合 tokens、次数与费用 */
    @Select("<script>"
            + "SELECT model_name AS modelName, bill_source AS billSource, COUNT(*) AS runs, "
            + "COALESCE(SUM(prompt_tokens), 0) AS promptTokens, "
            + "COALESCE(SUM(completion_tokens), 0) AS completionTokens, "
            + "COALESCE(SUM(cost_micros), 0) AS costMicros "
            + "FROM biz_run_usage WHERE user_id = #{userId} "
            + "AND created_at &gt;= #{from} AND created_at &lt; #{to} "
            + "<if test='projectId != null'>AND project_id = #{projectId} </if>"
            + "<if test='modelName != null and modelName != \"\"'>AND model_name = #{modelName} </if>"
            + "GROUP BY model_name, bill_source ORDER BY costMicros DESC"
            + "</script>")
    List<UsageModelAggRow> groupByModel(@Param("userId") Long userId,
                                        @Param("from") LocalDateTime from,
                                        @Param("to") LocalDateTime to,
                                        @Param("projectId") Long projectId,
                                        @Param("modelName") String modelName);

    /** 按项目聚合 tokens、次数与费用 */
    @Select("<script>"
            + "SELECT u.project_id AS projectId, p.name AS projectName, COUNT(*) AS runs, "
            + "COALESCE(SUM(u.prompt_tokens + u.completion_tokens), 0) AS totalTokens, "
            + "COALESCE(SUM(u.cost_micros), 0) AS costMicros "
            + "FROM biz_run_usage u "
            + "LEFT JOIN biz_project p ON p.id = u.project_id AND p.deleted = 0 "
            + "WHERE u.user_id = #{userId} "
            + "AND u.created_at &gt;= #{from} AND u.created_at &lt; #{to} "
            + "<if test='projectId != null'>AND u.project_id = #{projectId} </if>"
            + "<if test='modelName != null and modelName != \"\"'>AND u.model_name = #{modelName} </if>"
            + "GROUP BY u.project_id, p.name ORDER BY costMicros DESC"
            + "</script>")
    List<UsageProjectAggRow> groupByProject(@Param("userId") Long userId,
                                            @Param("from") LocalDateTime from,
                                            @Param("to") LocalDateTime to,
                                            @Param("projectId") Long projectId,
                                            @Param("modelName") String modelName);
}
