package com.researchos.papergraph;

import com.researchos.graph.KnowledgeRelationTypes;
import com.researchos.papergraph.PaperGraphDraftModels.EvidenceDraft;
import com.researchos.papergraph.PaperGraphDraftModels.NodeDraft;
import com.researchos.papergraph.PaperGraphDraftModels.RelationDraft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 单篇论文图谱草稿的确定性校验与去重：
 * 证据原文匹配、单篇论文内部去重、关系受控类型与证据约束、层级成环处理。
 */
public final class PaperGraphValidation {

    static final int MIN_EVIDENCE_LENGTH = 8;

    private PaperGraphValidation() {
    }

    public record ChunkRef(Long id, Integer pageNumber, String section, String text) {
    }

    public record PageRef(Integer pageNumber, String text) {
    }

    public record EvidenceMatch(Long chunkId, Integer pageNumber, String section) {
    }

    record NodeDedupResult(List<NodeDraft> nodes, Map<String, String> keyMapping) {
    }

    static String normalizeEvidenceText(String text) {
        if (text == null) {
            return "";
        }
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    /**
     * 证据必须能在来源论文的真实分块或页面中命中；页码以命中位置为准，不采用模型自报页码。
     */
    public static EvidenceMatch matchEvidence(String evidenceText, List<ChunkRef> chunks, List<PageRef> pages) {
        String normalized = normalizeEvidenceText(evidenceText);
        if (normalized.length() < MIN_EVIDENCE_LENGTH) {
            return null;
        }
        if (chunks != null) {
            for (ChunkRef chunk : chunks) {
                if (normalizeEvidenceText(chunk.text()).contains(normalized)) {
                    return new EvidenceMatch(chunk.id(), chunk.pageNumber(), chunk.section());
                }
            }
        }
        if (pages != null) {
            for (PageRef page : pages) {
                if (normalizeEvidenceText(page.text()).contains(normalized)) {
                    return new EvidenceMatch(null, page.pageNumber(), null);
                }
            }
        }
        return null;
    }

    static NodeDedupResult dedupeNodes(List<NodeDraft> input) {
        List<NodeDraft> result = new ArrayList<>();
        Map<String, String> keyMapping = new LinkedHashMap<>();
        Map<String, NodeDraft> byKey = new LinkedHashMap<>();
        for (NodeDraft node : input) {
            if (node == null || node.key == null) {
                continue;
            }
            String dedupKey = node.board + "|" + normalizeTitle(node.title);
            NodeDraft existing = byKey.get(dedupKey);
            if (existing == null) {
                byKey.put(dedupKey, node);
                result.add(node);
                continue;
            }
            keyMapping.put(node.key, existing.key);
            appendEvidence(existing.evidence, node.evidence);
            if (existing.summary == null || existing.summary.isBlank()) {
                existing.summary = node.summary;
            }
            if (existing.content == null || existing.content.isBlank()) {
                existing.content = node.content;
            }
            if (existing.confidence == null
                    || (node.confidence != null && node.confidence.compareTo(existing.confidence) > 0)) {
                existing.confidence = node.confidence;
            }
            existing.needsConfirmation = existing.needsConfirmation || node.needsConfirmation;
            if (PaperGraphSchema.CLAIM_AI.equals(node.claimNature)) {
                existing.claimNature = PaperGraphSchema.CLAIM_AI;
            }
            if (existing.methodNature == null) {
                existing.methodNature = node.methodNature;
            }
            if (existing.attributes.isEmpty() && !node.attributes.isEmpty()) {
                existing.attributes = new LinkedHashMap<>(node.attributes);
            }
        }
        return new NodeDedupResult(result, keyMapping);
    }

    static List<RelationDraft> dedupeRelations(List<RelationDraft> input) {
        Map<String, RelationDraft> byKey = new LinkedHashMap<>();
        for (RelationDraft relation : input) {
            if (relation == null || relation.relationType == null) {
                continue;
            }
            String key = relation.relationType + "|" + relationKeyPair(relation);
            RelationDraft existing = byKey.get(key);
            if (existing == null) {
                byKey.put(key, relation);
                continue;
            }
            appendEvidence(existing.evidence, relation.evidence);
            if (existing.description == null || existing.description.isBlank()) {
                existing.description = relation.description;
            }
            if (existing.confidence == null
                    || (relation.confidence != null && relation.confidence.compareTo(existing.confidence) > 0)) {
                existing.confidence = relation.confidence;
            }
            existing.needsConfirmation = existing.needsConfirmation || relation.needsConfirmation;
        }
        return new ArrayList<>(byKey.values());
    }

    static void appendEvidence(List<EvidenceDraft> target, List<EvidenceDraft> incoming) {
        if (incoming == null) {
            return;
        }
        for (EvidenceDraft candidate : incoming) {
            if (candidate == null) {
                continue;
            }
            boolean duplicate = target.stream().anyMatch(existing ->
                    Objects.equals(existing.evidenceNature, candidate.evidenceNature)
                            && Objects.equals(normalizeEvidenceText(existing.evidenceText),
                            normalizeEvidenceText(candidate.evidenceText)));
            if (!duplicate) {
                target.add(candidate);
            }
        }
    }

    static String relationKeyPair(RelationDraft relation) {
        if (KnowledgeRelationTypes.COMPARES.equals(relation.relationType)) {
            String left = relation.sourceKey == null ? "" : relation.sourceKey;
            String right = relation.targetKey == null ? "" : relation.targetKey;
            return left.compareTo(right) <= 0 ? left + "->" + right : right + "->" + left;
        }
        return (relation.sourceKey == null ? "" : relation.sourceKey) + "->"
                + (relation.targetKey == null ? "" : relation.targetKey);
    }

    static String normalizeTitle(String title) {
        if (title == null) {
            return "";
        }
        return title.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
