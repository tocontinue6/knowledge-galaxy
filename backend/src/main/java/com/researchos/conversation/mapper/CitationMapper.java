package com.researchos.conversation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.conversation.Citation;
import org.apache.ibatis.annotations.Mapper;

/**
 * 回答引用 Mapper。
 */
@Mapper
public interface CitationMapper extends BaseMapper<Citation> {
}
