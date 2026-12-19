package com.researchos.memory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.memory.model.UserMemory;
import org.apache.ibatis.annotations.Mapper;

/**
 * 个人记忆 Mapper。软删除统一写 deleted = 本行 id，查询显式过滤 deleted = 0。
 */
@Mapper
public interface UserMemoryMapper extends BaseMapper<UserMemory> {
}
