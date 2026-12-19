package com.researchos.graph.projection.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.graph.projection.GraphOutboxEvent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 图谱投影 Outbox Mapper。
 * 领取使用条件更新 + FOR UPDATE SKIP LOCKED，租约过期由 Worker 回收。
 */
@Mapper
public interface GraphOutboxMapper extends BaseMapper<GraphOutboxEvent> {

    @Select("SELECT batch_id FROM biz_graph_outbox "
            + "WHERE status IN ('PENDING', 'FAILED') "
            + "AND (next_retry_at IS NULL OR next_retry_at <= NOW(3)) "
            + "GROUP BY batch_id ORDER BY MIN(id) LIMIT #{limit}")
    List<String> findReadyBatchIds(@Param("limit") int limit);

    @Update("UPDATE biz_graph_outbox "
            + "SET status = 'PROCESSING', locked_by = #{token}, locked_until = #{lockedUntil}, updated_at = NOW(3) "
            + "WHERE batch_id = #{batchId} AND status IN ('PENDING', 'FAILED') "
            + "AND (next_retry_at IS NULL OR next_retry_at <= NOW(3)) "
            + "AND id IN ("
            + "  SELECT id FROM ("
            + "    SELECT id FROM biz_graph_outbox "
            + "    WHERE batch_id = #{batchId} AND status IN ('PENDING', 'FAILED') "
            + "      AND (next_retry_at IS NULL OR next_retry_at <= NOW(3)) "
            + "    ORDER BY id FOR UPDATE SKIP LOCKED"
            + "  ) t"
            + ")")
    int claimBatch(@Param("batchId") String batchId, @Param("token") String token,
                   @Param("lockedUntil") LocalDateTime lockedUntil);

    @Select("SELECT * FROM biz_graph_outbox "
            + "WHERE batch_id = #{batchId} AND locked_by = #{token} AND status = 'PROCESSING' "
            + "ORDER BY batch_sequence ASC")
    List<GraphOutboxEvent> selectClaimedBatch(@Param("batchId") String batchId,
                                              @Param("token") String token);

    @Select("SELECT COUNT(*) FROM biz_graph_outbox WHERE batch_id = #{batchId}")
    int countByBatch(@Param("batchId") String batchId);

    @Update("UPDATE biz_graph_outbox SET status = 'PENDING', locked_by = NULL, locked_until = NULL, updated_at = NOW(3) "
            + "WHERE locked_by = #{token} AND status = 'PROCESSING'")
    int releaseClaim(@Param("token") String token);

    @Update("UPDATE biz_graph_outbox SET status = 'PENDING', locked_by = NULL, locked_until = NULL, updated_at = NOW(3) "
            + "WHERE status = 'PROCESSING' AND locked_until < NOW(3)")
    int recoverExpiredLeases();

    @Update("UPDATE biz_graph_outbox "
            + "SET status = 'SUCCEEDED', processed_at = NOW(3), locked_by = NULL, locked_until = NULL, "
            + "    error_message = NULL, updated_at = NOW(3) "
            + "WHERE batch_id = #{batchId} AND status = 'PROCESSING' AND locked_by = #{token}")
    int markBatchSucceeded(@Param("batchId") String batchId, @Param("token") String token);

    @Update("UPDATE biz_graph_outbox "
            + "SET status = #{status}, retry_count = #{retryCount}, next_retry_at = #{nextRetryAt}, "
            + "    error_message = #{errorMessage}, locked_by = NULL, locked_until = NULL, updated_at = NOW(3) "
            + "WHERE batch_id = #{batchId} AND status = 'PROCESSING' AND locked_by = #{token}")
    int markBatchFailed(@Param("batchId") String batchId, @Param("token") String token,
                        @Param("status") String status, @Param("retryCount") int retryCount,
                        @Param("nextRetryAt") LocalDateTime nextRetryAt,
                        @Param("errorMessage") String errorMessage);

    @Select("SELECT COUNT(*) FROM biz_graph_outbox "
            + "WHERE project_id = #{projectId} AND status IN ('PENDING', 'PROCESSING', 'FAILED')")
    int countPendingByProject(@Param("projectId") Long projectId);

    @Select("SELECT COUNT(*) FROM biz_graph_outbox WHERE project_id = #{projectId} AND status = 'DEAD'")
    int countDeadByProject(@Param("projectId") Long projectId);

    @Select("SELECT COALESCE(MAX(id), 0) FROM biz_graph_outbox")
    Long maxId();
}
