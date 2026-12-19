package com.researchos.papergraph;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 新解析链路内部草稿对象：只在解析与校验阶段使用，落库前统一转换为草稿表实体。
 */
final class PaperGraphDraftModels {

    private PaperGraphDraftModels() {
    }

    static final class NodeDraft {
        String key;
        String board;
        String knowledgeType;
        String title;
        String summary;
        String content;
        String claimNature = PaperGraphSchema.CLAIM_AUTHOR;
        String methodNature;
        String parentKey;
        Map<String, Object> attributes = new LinkedHashMap<>();
        BigDecimal confidence;
        boolean needsConfirmation;
        List<EvidenceDraft> evidence = new ArrayList<>();
        int sortOrder;

        boolean isAiAnalysis() {
            return PaperGraphSchema.CLAIM_AI.equals(claimNature);
        }
    }

    static final class EvidenceDraft {
        String evidenceNature;
        String sourceKind = PaperGraphSchema.SOURCE_PARAGRAPH;
        Integer pageNumber;
        String section;
        String evidenceText;
        String reasoning;
        String evidenceLevel;
        Long chunkId;
        boolean needsConfirmation;
    }

    static final class RelationDraft {
        String key;
        String sourceKey;
        String targetKey;
        String relationType;
        String description;
        String evidenceNature;
        BigDecimal confidence;
        boolean needsConfirmation;
        List<EvidenceDraft> evidence = new ArrayList<>();
    }
}
