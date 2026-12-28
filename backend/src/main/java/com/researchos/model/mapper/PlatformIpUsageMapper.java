package com.researchos.model.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.model.PlatformIpUsage;
import org.apache.ibatis.annotations.Mapper;

/** 平台 API 按 IP 日消费统计；查询显式带 deleted = 0。 */
@Mapper
public interface PlatformIpUsageMapper extends BaseMapper<PlatformIpUsage> {
}
