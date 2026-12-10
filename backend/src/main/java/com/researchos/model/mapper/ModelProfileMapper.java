package com.researchos.model.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.model.ModelProfile;
import org.apache.ibatis.annotations.Mapper;

/**
 * 模型档案 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface ModelProfileMapper extends BaseMapper<ModelProfile> {
}
