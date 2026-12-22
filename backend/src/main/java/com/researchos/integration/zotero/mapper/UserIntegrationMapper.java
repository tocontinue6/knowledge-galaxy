package com.researchos.integration.zotero.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.integration.zotero.entity.UserIntegration;
import org.apache.ibatis.annotations.Mapper;

/**
 * 第三方服务授权连接 Mapper。软删除统一写 deleted = 本行 id，查询显式过滤 deleted = 0。
 */
@Mapper
public interface UserIntegrationMapper extends BaseMapper<UserIntegration> {
}
