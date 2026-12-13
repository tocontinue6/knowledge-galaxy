package com.researchos.graph.dto;

import com.researchos.knowledge.dto.KnowledgeSourceResponse;

import java.util.List;

/**
 * 关系详情：关系本身 + 可追溯的多条原文证据。
 * 关系响应中仍保留主证据快照字段，便于兼容历史数据。
 */
public record KnowledgeRelationDetailResponse(
        KnowledgeRelationResponse relation,
        List<KnowledgeSourceResponse> evidence
) {
}
