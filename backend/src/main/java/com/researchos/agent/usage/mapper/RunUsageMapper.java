package com.researchos.agent.usage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.agent.usage.RunUsage;
import org.apache.ibatis.annotations.Mapper;

/**
 * 运行用量 Mapper：只追加。
 */
@Mapper
public interface RunUsageMapper extends BaseMapper<RunUsage> {
}
