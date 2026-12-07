package com.researchos.graph.dto;

import java.math.BigDecimal;

/**
 * 图谱节点：一条知识条目。reviewStatus 让前端区分正式节点与待审核节点。
 */
public record GraphNodeResponse(
        Long id,
        String title,
        String knowledgeType,
        String reviewStatus,
        BigDecimal confidence,
        int sourceCount,
        int degree
) {
}
