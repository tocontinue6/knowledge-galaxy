package com.researchos.graph.dto;

import java.util.List;

/**
 * 跨论文探索结果：按查询意图分组返回论文与明确证据。
 * scopeNote 说明当前只覆盖已审核的明确关系，语义相似检索未启用。
 */
public record CrossPaperExploreResponse(
        Long knowledgeId,
        String title,
        String knowledgeType,
        String scopeNote,
        List<CrossPaperGroupResponse> groups
) {
}
