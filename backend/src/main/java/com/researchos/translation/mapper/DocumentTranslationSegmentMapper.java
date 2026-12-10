package com.researchos.translation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.translation.DocumentTranslationSegment;
import org.apache.ibatis.annotations.Mapper;

/**
 * 翻译段落 Mapper。分页读取由业务层限制单页上限。
 */
@Mapper
public interface DocumentTranslationSegmentMapper extends BaseMapper<DocumentTranslationSegment> {
}
