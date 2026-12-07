package com.researchos.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.task.TaskRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * 任务表 Mapper。
 */
@Mapper
public interface TaskMapper extends BaseMapper<TaskRecord> {
}
