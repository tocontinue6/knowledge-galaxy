package com.researchos.graph.dto;

/** 版本对比中的关系摘要。 */
public record GraphVersionEdgeItem(Long sourceId, Long targetId, String relationType, String label) {
}
