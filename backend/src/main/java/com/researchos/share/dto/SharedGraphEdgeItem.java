package com.researchos.share.dto;

/** 共享图谱关系边。 */
public record SharedGraphEdgeItem(
        Long id,
        Long sourceId,
        Long targetId,
        String relationType,
        String label
) {
}
