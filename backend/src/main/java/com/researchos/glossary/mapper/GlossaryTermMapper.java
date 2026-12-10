package com.researchos.glossary.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.glossary.GlossaryTerm;
import org.apache.ibatis.annotations.Mapper;

/**
 * 项目术语 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface GlossaryTermMapper extends BaseMapper<GlossaryTerm> {
}
