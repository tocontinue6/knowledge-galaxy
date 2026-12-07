package com.researchos.quota.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.quota.AiUsage;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 用量流水 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface AiUsageMapper extends BaseMapper<AiUsage> {
}
