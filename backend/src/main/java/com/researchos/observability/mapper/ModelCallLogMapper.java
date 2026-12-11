package com.researchos.observability.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.observability.ModelCallLog;
import com.researchos.observability.dto.ModelCallDailyRow;
import com.researchos.observability.dto.ModelCallErrorRow;
import com.researchos.observability.dto.ModelCallModelRow;
import com.researchos.observability.dto.ModelCallTotalRow;
import com.researchos.observability.dto.ModelStatusRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 模型调用日志 Mapper：只追加；看板聚合在数据库侧完成，避免大范围数据进内存。
 */
@Mapper
public interface ModelCallLogMapper extends BaseMapper<ModelCallLog> {

    @Select("SELECT COUNT(*) AS total, "
            + "CAST(SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END) AS SIGNED) AS successCalls, "
            + "CAST(COALESCE(AVG(latency_ms), 0) AS SIGNED) AS avgLatencyMs "
            + "FROM biz_model_call_log WHERE created_at >= #{from} AND created_at < #{to}")
    ModelCallTotalRow total(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("SELECT model_name AS modelName, MAX(provider) AS provider, COUNT(*) AS calls, "
            + "CAST(SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END) AS SIGNED) AS successCalls, "
            + "CAST(COALESCE(AVG(latency_ms), 0) AS SIGNED) AS avgLatencyMs, "
            + "CAST(COALESCE(SUM(prompt_tokens), 0) AS SIGNED) AS promptTokens, "
            + "CAST(COALESCE(SUM(completion_tokens), 0) AS SIGNED) AS completionTokens "
            + "FROM biz_model_call_log WHERE created_at >= #{from} AND created_at < #{to} "
            + "GROUP BY model_name ORDER BY calls DESC")
    List<ModelCallModelRow> byModel(@Param("from") LocalDateTime from,
                                    @Param("to") LocalDateTime to);

    @Select("SELECT error_code AS errorCode, COUNT(*) AS calls FROM biz_model_call_log "
            + "WHERE status = 'FAILED' AND error_code IS NOT NULL "
            + "AND created_at >= #{from} AND created_at < #{to} "
            + "GROUP BY error_code ORDER BY calls DESC LIMIT 5")
    List<ModelCallErrorRow> topErrors(@Param("from") LocalDateTime from,
                                      @Param("to") LocalDateTime to);

    @Select("SELECT DATE_FORMAT(created_at, '%Y-%m-%d') AS statDate, COUNT(*) AS calls, "
            + "CAST(SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END) AS SIGNED) AS successCalls, "
            + "CAST(COALESCE(AVG(latency_ms), 0) AS SIGNED) AS avgLatencyMs "
            + "FROM biz_model_call_log WHERE created_at >= #{from} AND created_at < #{to} "
            + "GROUP BY statDate ORDER BY statDate")
    List<ModelCallDailyRow> daily(@Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to);

    @Select("SELECT latency_ms FROM biz_model_call_log "
            + "WHERE created_at >= #{from} AND created_at < #{to} "
            + "ORDER BY latency_ms ASC LIMIT 50000")
    List<Integer> latencies(@Param("from") LocalDateTime from,
                            @Param("to") LocalDateTime to);

    @Select("SELECT model_name AS modelName, model_profile_id AS modelProfileId, COUNT(*) AS calls, "
            + "CAST(SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END) AS SIGNED) AS successCalls, "
            + "CAST(COALESCE(AVG(latency_ms), 0) AS SIGNED) AS avgLatencyMs "
            + "FROM biz_model_call_log WHERE user_id = #{userId} "
            + "AND created_at >= #{from} AND created_at < #{to} "
            + "GROUP BY model_name, model_profile_id ORDER BY calls DESC")
    List<ModelStatusRow> statusByUser(@Param("userId") Long userId,
                                      @Param("from") LocalDateTime from,
                                      @Param("to") LocalDateTime to);
}
