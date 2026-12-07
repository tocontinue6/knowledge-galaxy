package com.researchos.quota.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.quota.AiPlan;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 套餐 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface AiPlanMapper extends BaseMapper<AiPlan> {
}
