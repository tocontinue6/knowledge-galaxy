package com.researchos.memory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.memory.model.MemoryFeedback;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆反馈 Mapper（只追加）。
 */
@Mapper
public interface MemoryFeedbackMapper extends BaseMapper<MemoryFeedback> {
}
