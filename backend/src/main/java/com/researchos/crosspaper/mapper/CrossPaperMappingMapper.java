package com.researchos.crosspaper.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.crosspaper.CrossPaperMapping;
import org.apache.ibatis.annotations.Mapper;

/** 查询显式带 deleted = 0 */
@Mapper
public interface CrossPaperMappingMapper extends BaseMapper<CrossPaperMapping> {
}
