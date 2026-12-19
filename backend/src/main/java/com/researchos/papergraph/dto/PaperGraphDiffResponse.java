package com.researchos.papergraph.dto;

import java.util.List;

/**
 * 新草稿与当前正式图谱的差异（AI 重新分析结果仅以差异/新草稿供用户处理，不覆盖正式图谱）。
 */
public record PaperGraphDiffResponse(
        Long draftId,
        Long formalId,
        boolean hasFormal,
        boolean identical,
        int addedNodeCount,
        int removedNodeCount,
        int changedNodeCount,
        int addedRelationCount,
        int removedRelationCount,
        int changedRelationCount,
        List<DiffItem> addedNodes,
        List<DiffItem> removedNodes,
        List<DiffItem> changedNodes,
        List<DiffItem> addedRelations,
        List<DiffItem> removedRelations,
        List<DiffItem> changedRelations) {

    public record DiffItem(String key, String title, String detail, List<String> changes) {
    }
}
