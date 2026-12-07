package com.researchos.literature.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.literature.PaperSummary;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文献摘要 Mapper。
 */
@Mapper
public interface PaperSummaryMapper extends BaseMapper<PaperSummary> {
}
