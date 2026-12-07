package com.researchos.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.audit.OperationLogArchive;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 审计归档 Mapper：分批把主表历史行搬到归档表并清理主表，避免一次性长事务。
 */
@Mapper
public interface OperationLogArchiveMapper extends BaseMapper<OperationLogArchive> {

    @Insert("INSERT INTO sys_operation_log_archive "
            + "(id, actor_id, action, target_type, target_id, detail, ip, trace_id, created_at) "
            + "SELECT id, actor_id, action, target_type, target_id, detail, ip, trace_id, created_at "
            + "FROM sys_operation_log WHERE created_at < #{cutoff} ORDER BY id LIMIT #{limit}")
    int copyBatch(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);

    @Delete("DELETE FROM sys_operation_log WHERE created_at < #{cutoff} ORDER BY id LIMIT #{limit}")
    int deleteBatch(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);
}
