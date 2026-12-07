package com.researchos.literature.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.literature.PaperChunk;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 文献分块 Mapper。
 */
@Mapper
public interface PaperChunkMapper extends BaseMapper<PaperChunk> {

    @Update("UPDATE biz_paper_chunk SET deleted = id WHERE paper_id = #{paperId} AND deleted = 0")
    int softDeleteByPaper(@Param("paperId") Long paperId);
}
