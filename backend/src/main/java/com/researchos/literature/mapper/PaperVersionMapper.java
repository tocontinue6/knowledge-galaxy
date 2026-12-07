package com.researchos.literature.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.literature.PaperVersion;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文献版本档案 Mapper。
 */
@Mapper
public interface PaperVersionMapper extends BaseMapper<PaperVersion> {
}
