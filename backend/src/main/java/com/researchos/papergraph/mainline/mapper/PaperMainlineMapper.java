package com.researchos.papergraph.mainline.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.papergraph.mainline.PaperMainline;
import org.apache.ibatis.annotations.Mapper;

/** 研究主线版本表 Mapper（查询显式带 deleted = 0） */
@Mapper
public interface PaperMainlineMapper extends BaseMapper<PaperMainline> {
}
