package com.researchos.graph.dto;

/**
 * 多图谱查询参数。view 缺省为综合探索；所有筛选条件均可组合。
 *
 * <p>depth 仅在传入 nodeId 时生效，限制 1-2 跳；limit 控制单次返回节点数，
 * 超出时通过响应中的 truncated 标记，避免大图谱一次性全量加载。</p>
 */
public record GraphQuery(
        String view,
        String keyword,
        Long paperId,
        String knowledgeType,
        String relationType,
        String reviewStatus,
        Long nodeId,
        Integer depth,
        Integer limit,
        boolean includePendingRelations
) {
}
