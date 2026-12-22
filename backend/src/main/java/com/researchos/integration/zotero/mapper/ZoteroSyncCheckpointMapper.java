package com.researchos.integration.zotero.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.integration.zotero.entity.ZoteroSyncCheckpoint;
import org.apache.ibatis.annotations.Mapper;

/**
 * Zotero 同步游标 Mapper。软删除统一写 deleted = 本行 id，查询显式过滤 deleted = 0。
 */
@Mapper
public interface ZoteroSyncCheckpointMapper extends BaseMapper<ZoteroSyncCheckpoint> {
}
