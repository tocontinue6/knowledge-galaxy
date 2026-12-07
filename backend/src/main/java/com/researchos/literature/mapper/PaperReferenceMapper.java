package com.researchos.literature.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.literature.PaperReference;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文献引用关系 Mapper。
 */
@Mapper
public interface PaperReferenceMapper extends BaseMapper<PaperReference> {
}
