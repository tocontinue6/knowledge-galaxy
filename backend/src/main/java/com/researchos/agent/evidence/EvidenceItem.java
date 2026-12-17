package com.researchos.agent.evidence;

import java.util.Map;

/**
 * 统一证据项：原文分块、已审核知识、知识关系、关系证据共用一种结构。
 * meta 保留关系类型、标签、判定方式、来源标题等原始字段，不做类型收敛。
 */
public record EvidenceItem(Kind kind, Long refId, Long paperId, Long chunkId, Long knowledgeId,
                           Long relationId, Integer pageNumber, String title, String text,
                           double score, Map<String, Object> meta) {

    public enum Kind {
        CHUNK, KNOWLEDGE, RELATION, RELATION_EVIDENCE
    }

    public EvidenceItem {
        title = title == null ? "" : title;
        text = text == null ? "" : text;
        meta = meta == null ? Map.of() : Map.copyOf(meta);
    }

    /** 去重键：同一类、同一来源、同一分块只保留一次 */
    public String dedupKey() {
        return kind + ":" + refId + ":" + (paperId == null ? "" : paperId)
                + ":" + (chunkId == null ? "" : chunkId);
    }

    /** 关系是否带可回溯的原文位置或证据文本 */
    public boolean hasOriginalEvidence() {
        return paperId != null && (pageNumber != null || !text.isBlank());
    }
}
