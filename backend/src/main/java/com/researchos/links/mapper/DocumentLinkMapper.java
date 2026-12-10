package com.researchos.links.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.links.DocumentLink;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文献内链接 Mapper。唯一键 (paper_id, url_hash, deleted) 负责去重。
 */
@Mapper
public interface DocumentLinkMapper extends BaseMapper<DocumentLink> {
}
