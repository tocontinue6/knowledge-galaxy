package com.researchos.audit;

import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 审计日志归档行：结构与主表一致，仅存放超过保留期的历史记录，只读。
 */
@TableName("sys_operation_log_archive")
public class OperationLogArchive extends OperationLog {
}
