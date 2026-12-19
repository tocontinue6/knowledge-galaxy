package com.researchos.graph.projection.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.graph.projection.GraphRouteLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 图查询路由日志 Mapper（只追加）。
 */
@Mapper
public interface GraphRouteLogMapper extends BaseMapper<GraphRouteLog> {
}
