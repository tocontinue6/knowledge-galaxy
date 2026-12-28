package com.researchos.agent.evidence;

import java.util.List;

/**
 * 证据评估结果（v1）：任务相关的可回答性判断，不暴露未经校准的质量分或置信度。
 * 旧字段 insufficient 由本对象统一派生（status == INSUFFICIENT），不得新旧字段分别计算。
 */
public record EvidenceAssessment(
        EvidenceStatus status,
        int evidenceCount,
        int originalChunkCount,
        int knowledgeCount,
        int relationCount,
        int relationEvidenceCount,
        boolean retrievalSucceeded,
        boolean citationAvailable,
        boolean conflictDetected,
        boolean budgetTruncated,
        List<String> insufficientReasons,
        List<String> missingEvidenceTypes,
        String assessmentVersion) {

    public static final String VERSION = "v1";

    public static final String REASON_NO_EVIDENCE = "NO_EVIDENCE";
    public static final String REASON_NO_ORIGINAL_CHUNK = "NO_ORIGINAL_CHUNK";
    public static final String REASON_NOT_ENOUGH_CHUNKS = "NOT_ENOUGH_CHUNKS";
    public static final String REASON_LOW_CHUNK_SCORE = "LOW_CHUNK_SCORE";
    public static final String REASON_CONFLICT = "CONFLICT";
    public static final String REASON_BUDGET_TRUNCATED = "BUDGET_TRUNCATED";

    public static final String MISSING_ANY_EVIDENCE = "ANY_EVIDENCE";
    public static final String MISSING_ORIGINAL_CHUNK = "ORIGINAL_CHUNK";

    public EvidenceAssessment {
        status = status == null ? EvidenceStatus.INSUFFICIENT : status;
        insufficientReasons = insufficientReasons == null ? List.of() : List.copyOf(insufficientReasons);
        missingEvidenceTypes = missingEvidenceTypes == null ? List.of() : List.copyOf(missingEvidenceTypes);
        assessmentVersion = assessmentVersion == null || assessmentVersion.isBlank()
                ? VERSION : assessmentVersion;
    }

    public boolean insufficient() {
        return status == EvidenceStatus.INSUFFICIENT;
    }

    /** 无任何证据且无概览时的空评估，供 {@link EvidenceBundle#empty()} 使用 */
    public static EvidenceAssessment emptyInsufficient() {
        return new EvidenceAssessment(EvidenceStatus.INSUFFICIENT, 0, 0, 0, 0, 0, false, false,
                false, false, List.of(REASON_NO_EVIDENCE), List.of(MISSING_ANY_EVIDENCE), VERSION);
    }
}
