package com.researchos.quota.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.quota.AiQuota;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户 AI 额度 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface AiQuotaMapper extends BaseMapper<AiQuota> {
}
