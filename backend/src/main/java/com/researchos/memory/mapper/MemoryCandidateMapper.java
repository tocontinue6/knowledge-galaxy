package com.researchos.memory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.memory.model.MemoryCandidate;
import org.apache.ibatis.annotations.Mapper;

/**
 * 候选记忆 Mapper。同一用户相同 content_hash 只保留一条候选。
 */
@Mapper
public interface MemoryCandidateMapper extends BaseMapper<MemoryCandidate> {
}
