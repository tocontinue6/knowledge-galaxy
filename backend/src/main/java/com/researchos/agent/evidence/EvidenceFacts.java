package com.researchos.agent.evidence;

/**
 * 证据评估输入事实：由融合层在预算截断后统计，避免评估器重复计算。
 * candidateCount 为进入预算前召回的候选总数（判断检索是否成功）；evidenceCount 为实际进入上下文的证据数。
 */
public record EvidenceFacts(
        int evidenceCount,
        int chunkCount,
        int knowledgeCount,
        int relationCount,
        int relationEvidenceCount,
        int candidateCount,
        double topChunkScore,
        boolean truncated,
        boolean budgetExhausted,
        boolean conflictDetected,
        String overviewText,
        String userQuestion) {

    public EvidenceFacts {
        overviewText = overviewText == null ? "" : overviewText;
        userQuestion = userQuestion == null ? "" : userQuestion;
    }
}
