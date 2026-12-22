package com.researchos.crosspaper.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.crosspaper.CrossPaperEntity;
import org.apache.ibatis.annotations.Mapper;

/** 查询显式带 deleted = 0 */
@Mapper
public interface CrossPaperEntityMapper extends BaseMapper<CrossPaperEntity> {
}
