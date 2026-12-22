package com.researchos.crosspaper.dto;

import java.util.List;

/**
 * 跨论文知识关联与联合阅读接口响应结构（字段与前端 types/crossPaper.ts 对齐）。
 */
public final class CrossPaperDtos {

    private CrossPaperDtos() {
    }

    /** 弹框中的关联论文条目：只展示标题、相关度与选择所需信息，不返回长摘要 */
    public record RelatedPaperItem(
            Long paperId,
            String title,
            int relevanceScore,
            String relevanceLabel,
            String matchType,
            String matchTypeLabel,
            double confidence,
            String matchReason,
            int evidenceCount,
            String matchedNodeTitle,
            Long matchedNodeId) {
    }

    public record EntityInfo(
            Long entityId,
            String canonicalName,
            String knowledgeType,
            String knowledgeCategory,
            String entityLevel,
            String definition,
            String familyName,
            Long familyId) {
    }

    /** 节点点击「查看」后的关联论文查询结果 */
    public record RelatedPapersResponse(
            Long projectId,
            Long paperId,
            Long nodeId,
            String nodeTitle,
            String knowledgeType,
            String status,
            boolean matching,
            Long taskId,
            EntityInfo entity,
            String matchType,
            String matchTypeLabel,
            Double confidence,
            String matchReason,
            List<RelatedPaperItem> relatedPapers) {
    }

    /** 联合阅读页单个证据定位项 */
    public record JointReadingEvidence(
            Long evidenceId,
            Long nodeId,
            String nodeTitle,
            String nodeKnowledgeType,
            String matchType,
            String matchTypeLabel,
            String evidenceNature,
            String sourceKind,
            Long chunkId,
            Integer pageNumber,
            String section,
            String evidenceText,
            String reasoning,
            boolean needsConfirmation) {
    }

    /** 联合阅读页单篇论文及其证据定位 */
    public record JointReadingPaper(
            Long paperId,
            String title,
            Long fileId,
            String fileType,
            Integer pageCount,
            String matchType,
            String matchTypeLabel,
            int relevanceScore,
            List<JointReadingEvidence> evidences) {
    }

    public record JointReadingResponse(
            Long projectId,
            Long entityId,
            String canonicalName,
            String knowledgeType,
            String entityLevel,
            String definition,
            String familyName,
            Long nodeId,
            String nodeTitle,
            Long sourcePaperId,
            List<JointReadingPaper> papers) {
    }

    public record CompareAnalysisRequest(Long paperId, Long nodeId, List<Long> paperIds) {
    }

    public record EvidenceRef(Long paperId, Integer pageNumber, String quote) {
    }

    public record PaperUsage(Long paperId, String title, String usage) {
    }

    public record ComparePoint(String text, List<Long> paperIds, List<EvidenceRef> evidenceRefs) {
    }

    public record CompareAnalysisResponse(
            Long entityId,
            String canonicalName,
            List<PaperUsage> papers,
            List<ComparePoint> commonalities,
            List<ComparePoint> differences,
            String note) {
    }

    public record MatchRequest(Long paperId) {
    }

    public record MatchTaskResponse(
            Long crossTaskId,
            Long taskId,
            Long projectId,
            Long paperId,
            String scope,
            String status) {
    }
}
