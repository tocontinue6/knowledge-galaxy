package com.researchos.literature.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.literature.PaperPage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 文献页 Mapper。重解析时按行删除（deleted = 本行 id），
 * 不可用常量值：唯一索引带 deleted，常量会让多次重解析互相冲突。
 */
@Mapper
public interface PaperPageMapper extends BaseMapper<PaperPage> {

    @Update("UPDATE biz_paper_page SET deleted = id WHERE paper_id = #{paperId} AND deleted = 0")
    int softDeleteByPaper(@Param("paperId") Long paperId);
}
