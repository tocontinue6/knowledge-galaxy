package com.researchos.literature.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.literature.Paper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文献 Mapper。
 */
@Mapper
public interface PaperMapper extends BaseMapper<Paper> {
}
