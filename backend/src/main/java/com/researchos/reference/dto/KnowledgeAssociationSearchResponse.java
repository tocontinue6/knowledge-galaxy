package com.researchos.reference.dto;

import java.util.List;

/**
 * 基于核心论文正式知识节点多路检索候选论文的结果摘要。
 * 检索只生成/更新候选并保留来源，不代表已经确认关联；A/B/C/D 关联由 AI 精筛判定。
 */
public record KnowledgeAssociationSearchResponse(
        Long projectId,
        Long corePaperId,
        List<AnchorSummary> anchorsUsed,
        int queryCount,
        int fetchedCount,
        int createdCount,
        int updatedCount,
        int skippedCount,
        List<String> warnings,
        String message) {

    public record AnchorSummary(
            Long nodeId,
            String title,
            String knowledgeType,
            String englishName,
            List<String> aliases,
            int priority) {
    }
}
