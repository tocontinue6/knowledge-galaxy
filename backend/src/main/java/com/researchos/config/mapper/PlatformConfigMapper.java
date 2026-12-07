package com.researchos.config.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.config.PlatformConfig;
import org.apache.ibatis.annotations.Mapper;

/**
 * 平台参数 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface PlatformConfigMapper extends BaseMapper<PlatformConfig> {
}
