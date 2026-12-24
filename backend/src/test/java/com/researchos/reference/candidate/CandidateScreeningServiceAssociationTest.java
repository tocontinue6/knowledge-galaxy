package com.researchos.reference.candidate;

import com.researchos.common.util.JsonUtils;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.search.AcademicSearchProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证跨论文知识节点关联精筛的评分、证据完整度限制和 A/B/C/D 分类落库逻辑。
 */
class CandidateScreeningServiceAssociationTest {

    private final AcademicSearchProperties properties = new AcademicSearchProperties();

    private CandidateScreeningService newService() {
        return new CandidateScreeningService(null, null, null, null, null, null,
                null, null, null, null, null, null, properties);
    }

    private KnowledgeAnchor anchor() {
        return new KnowledgeAnchor(101L, "Decoupled Contrastive Learning", "Decoupled Contrastive Learning",
                "Decoupled Contrastive Learning", List.of("DCL"), "METHOD", "METHOD",
                "解耦式对比学习方法", "Multi-view Contrastive Learning",
                List.of("核心论文提出解耦式对比学习目标。"), 1);
    }

    private ReferencePaper candidate(long id, String title, String abstractText) {
        ReferencePaper paper = new ReferencePaper();
        paper.setId(id);
        paper.setTitle(title);
        paper.setSourceType(CandidateRules.SOURCE_KNOWLEDGE);
        paper.setMatchStatus("MATCHED");
        paper.setAbstractText(abstractText);
        return paper;
    }

    private Map<String, Object> item(long candidateId, String connectionType, Long nodeId,
                                     double same, double family, double variant,
                                     double problem, double route, String confidence) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("candidateId", candidateId);
        map.put("connectionType", connectionType);
        map.put("matchedKnowledgeNodeId", nodeId);
        map.put("matchedKnowledgeNodeTitle", "Decoupled Contrastive Learning");
        map.put("sameEntityStrength", same);
        map.put("familyMemberStrength", family);
        map.put("variantStrength", variant);
        map.put("problemSimilarity", problem);
        map.put("routeComparisonValue", route);
        map.put("associationReason", "候选论文与核心节点存在明确技术关联。");
        map.put("candidateEvidence", "候选摘要证据。");
        map.put("coreEvidence", "核心节点证据。");
        map.put("confidence", confidence);
        map.put("verificationStatus", "CONFIRMED");
        return map;
    }

    private String raw(Map<String, Object>... items) {
        Map<String, Object> root = new LinkedHashMap<>();
        List<Map<String, Object>> list = new ArrayList<>(List.of(items));
        root.put("candidates", list);
        return JsonUtils.toJson(root);
    }

    @Test
    void sameEntityWithAbstractOnlyIsCappedAndPendingVerify() {
        ReferencePaper a = candidate(501L, "Decoupled Contrastive Learning for Multi-view", "候选论文摘要证据。");
        String output = raw(item(501L, "A", 101L, 90, 60, 10, 90, 80, "HIGH"));
        Map<Long, CandidateScreeningService.Screening> result =
                newService().parseScreenings(output, List.of(a), List.of(anchor()));

        CandidateScreeningService.Screening screening = result.get(501L);
        assertNotNull(screening);
        assertEquals("A", screening.connectionType());
        assertEquals(101L, screening.matchedKnowledgeNodeId());
        assertEquals("ABSTRACT_ONLY", screening.evidenceCompleteness());
        assertEquals("PENDING_VERIFY", screening.verificationStatus());
        // 摘要级证据不能进入高度相关（80+），且 HIGH 被降为 MEDIUM
        assertTrue(screening.associationScore().doubleValue() <= 79.0);
        assertEquals("MEDIUM", screening.recommendationLevel());
        assertEquals("MEDIUM", screening.confidence());
        assertNotNull(screening.coreEvidence());
        assertTrue(screening.candidateEvidence().contains("证据"));
    }

    @Test
    void titleOnlyVariantIsSupplementAndLowConfidence() {
        ReferencePaper c = candidate(502L, "Improved Multi-level Contrastive Learning", null);
        String output = raw(item(502L, "C", 101L, 10, 40, 85, 80, 80, "HIGH"));
        Map<Long, CandidateScreeningService.Screening> result =
                newService().parseScreenings(output, List.of(c), List.of(anchor()));

        CandidateScreeningService.Screening screening = result.get(502L);
        assertNotNull(screening);
        assertEquals("C", screening.connectionType());
        assertEquals("TITLE_ONLY", screening.evidenceCompleteness());
        assertEquals("PENDING_VERIFY", screening.verificationStatus());
        assertEquals("LOW", screening.confidence());
        // 仅标题元数据时封顶到 mediumThreshold - 1，并体现证据不确定性
        assertTrue(screening.associationScore().doubleValue() < 60.0);
        assertEquals("SUPPLEMENT", screening.recommendationLevel());
        assertEquals("仅获取到候选论文标题与元数据，暂无摘要或全文证据", screening.candidateEvidence());
    }

    @Test
    void differentRouteIsCappedInSupplementRange() {
        ReferencePaper d = candidate(503L, "Another Clustering Approach", "同一研究问题下的其他技术路线摘要。");
        String output = raw(item(503L, "D", 101L, 0, 10, 0, 90, 85, "HIGH"));
        Map<Long, CandidateScreeningService.Screening> result =
                newService().parseScreenings(output, List.of(d), List.of(anchor()));

        CandidateScreeningService.Screening screening = result.get(503L);
        assertNotNull(screening);
        assertEquals("D", screening.connectionType());
        assertTrue(screening.associationScore().doubleValue() <= 59.0);
        assertEquals("SUPPLEMENT", screening.recommendationLevel());
        assertEquals("PENDING_VERIFY", screening.verificationStatus());
        assertEquals("MEDIUM", screening.confidence());
    }

    @Test
    void noneOrInvalidNodeGetsZeroAndNotRecommended() {
        ReferencePaper none = candidate(504L, "Unrelated Topic", "无关摘要。");
        ReferencePaper invalid = candidate(505L, "Fake Node", "关联到不存在的节点。");
        String output = raw(
                item(504L, "NONE", null, 90, 90, 90, 90, 90, "HIGH"),
                item(505L, "A", 999L, 95, 70, 20, 90, 80, "HIGH"));
        Map<Long, CandidateScreeningService.Screening> result =
                newService().parseScreenings(output, List.of(none, invalid), List.of(anchor()));

        CandidateScreeningService.Screening first = result.get(504L);
        assertNotNull(first);
        assertEquals("NONE", first.connectionType());
        assertEquals(0.0, first.associationScore().doubleValue());
        assertEquals("NOT_RECOMMENDED", first.recommendationLevel());
        assertEquals("NOT_VERIFIED", first.verificationStatus());
        assertNull(first.matchedKnowledgeNodeId());

        CandidateScreeningService.Screening second = result.get(505L);
        assertNotNull(second);
        // 编造的节点 ID 不被接受，强制降为 NONE 且低于默认推荐阈值
        assertEquals("NONE", second.connectionType());
        assertNull(second.matchedKnowledgeNodeId());
        assertTrue(second.associationScore().doubleValue() < 40.0);
        assertEquals("NOT_RECOMMENDED", second.recommendationLevel());
        assertEquals("NOT_VERIFIED", second.verificationStatus());
    }

    @Test
    void legacyOutputStillParsedConservatively() {
        ReferencePaper legacy = candidate(506L, "Legacy Candidate", "摘要。");
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("candidateId", 506L);
        old.put("contentRelevance", 80);
        old.put("methodRelevance", 85);
        old.put("relevanceType", "BOTH");
        old.put("reason", "旧版精筛理由");
        old.put("confidence", "HIGH");
        old.put("verificationStatus", "CONFIRMED");
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("candidates", List.of(old));
        Map<Long, CandidateScreeningService.Screening> result = newService()
                .parseScreenings(JsonUtils.toJson(root), List.of(legacy), List.of(anchor()));

        CandidateScreeningService.Screening screening = result.get(506L);
        assertNotNull(screening);
        assertEquals("NONE", screening.connectionType());
        assertNull(screening.matchedKnowledgeNodeId());
        assertEquals("NOT_VERIFIED", screening.verificationStatus());
        assertEquals("LOW", screening.confidence());
        assertEquals(0.0, screening.associationScore().doubleValue());
        assertEquals("NOT_RECOMMENDED", screening.recommendationLevel());
    }
}
