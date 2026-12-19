package com.researchos.papergraph.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 草稿 / 正式图谱重要语义关联创建或编辑请求。
 * 层级归属关系由节点父子结构自动维护，不允许通过本请求直接创建或修改。
 */
public record PaperGraphRelationRequest(
        Long sourceNodeId,
        Long targetNodeId,
        String relationType,
        String description,
        String evidenceNature,
        BigDecimal confidence,
        Boolean needsConfirmation,
        List<PaperGraphEvidenceRequest> evidence) {
}
