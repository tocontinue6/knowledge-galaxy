package com.researchos.graph.router;

import com.researchos.graph.dto.GraphQuery;
import org.springframework.stereotype.Component;

/**
 * 图查询路由策略：决定查询条件是否必须由 MySQL 处理。
 *
 * <p>P0 审计 C1：关键词匹配、来源论文筛选与待审核边都不在 Neo4j 投影内，
 * 这类图谱视图请求即使启用 Neo4j 也必须回 MySQL，避免结果缺边或少节点。</p>
 */
@Component
public class GraphQueryPolicy {

    public boolean requiresMysql(GraphQuery query) {
        if (query == null) {
            return false;
        }
        boolean hasKeyword = query.keyword() != null && !query.keyword().isBlank();
        return hasKeyword || query.paperId() != null || query.includePendingRelations();
    }
}
