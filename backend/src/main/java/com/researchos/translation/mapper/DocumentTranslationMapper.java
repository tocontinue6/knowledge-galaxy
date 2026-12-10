package com.researchos.translation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.translation.DocumentTranslation;
import org.apache.ibatis.annotations.Mapper;

/**
 * 全文翻译 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface DocumentTranslationMapper extends BaseMapper<DocumentTranslation> {
}
