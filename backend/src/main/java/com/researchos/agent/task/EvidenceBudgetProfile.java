package com.researchos.agent.task;

/**
 * 证据预算档案（字符口径，与现网 EvidenceProperties 保持一致）：
 * QA 默认档案必须等于现网值（总 6000 / chunk 2400 / 关系 1800 / 知识 1200 / 关系证据 600）。
 */
public record EvidenceBudgetProfile(
        String taskType,
        int maxTotalChars,
        int maxChunkChars,
        int maxRelationChars,
        int maxKnowledgeChars,
        int maxRelationEvidenceChars,
        int minHits,
        double minScore) {
}
