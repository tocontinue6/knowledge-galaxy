package com.researchos.graph.dto;

import java.util.List;

/**
 * AI 关系推荐结果：新生成的候选关系全部为 PENDING，等待人工确认。
 */
public record RelationSuggestResponse(int createdCount, List<KnowledgeRelationResponse> relations) {
}
