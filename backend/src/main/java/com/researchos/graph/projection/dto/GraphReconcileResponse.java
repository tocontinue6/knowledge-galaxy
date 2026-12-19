package com.researchos.graph.projection.dto;

/**
 * 项目图谱对账结果响应。
 */
public record GraphReconcileResponse(
        Long projectId,
        int totalDiff,
        int repaired,
        int remainingDiff,
        int nodeMissing,
        int nodeExtra,
        int nodeAttrMismatch,
        int relationMissing,
        int relationExtra,
        int relationAttrMismatch,
        int relationEndpointMismatch,
        int projectMismatch,
        int versionLag,
        int orphanRelations,
        int tombstoneResidual,
        int evidenceMissing,
        boolean selfCheckPassed
) {
}
