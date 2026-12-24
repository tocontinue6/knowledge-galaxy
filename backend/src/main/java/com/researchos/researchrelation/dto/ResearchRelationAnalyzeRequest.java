package com.researchos.researchrelation.dto;

import java.util.List;

/**
 * 手动分析/重新分析研究关系：relatedPaperIds 为空时处理当前核心论文下全部已纳入关联论文。
 */
public record ResearchRelationAnalyzeRequest(
        Long corePaperId,
        List<Long> relatedPaperIds,
        Boolean force) {
}
