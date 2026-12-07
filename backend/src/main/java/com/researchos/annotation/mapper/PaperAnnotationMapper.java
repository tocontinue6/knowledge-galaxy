package com.researchos.annotation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.annotation.PaperAnnotation;
import org.apache.ibatis.annotations.Mapper;

/**
 * PDF 批注 Mapper。软删除统一写 deleted = 本行 id，查询显式过滤 deleted = 0。
 */
@Mapper
public interface PaperAnnotationMapper extends BaseMapper<PaperAnnotation> {
}
