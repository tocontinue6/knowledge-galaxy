package com.researchos.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.audit.OperationLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 审计日志 Mapper（只追加）。
 */
@Mapper
public interface OperationLogMapper extends BaseMapper<OperationLog> {
}
