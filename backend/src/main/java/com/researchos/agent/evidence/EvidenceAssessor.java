package com.researchos.agent.evidence;

import com.researchos.agent.task.EvidenceBudgetProfile;
import com.researchos.agent.task.TaskPolicy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 证据充分性评估（v1，任务相关，规则可解释）：
 * 1) 完全无证据且无数据概览 → INSUFFICIENT；
 * 2) 项目数据查询（数量/清单/状态类问题 + 当前用户授权范围内的项目/用户概览）→ SUFFICIENT（E4 业务数据证据）；
 * 3) 任务要求原文证据时，进入上下文的 chunk 数量不足或最高分低于门槛 → INSUFFICIENT；
 * 4) 其余情况：存在未解冲突或预算截断保守判 PARTIAL（一期无法判断被截断证据是否关键），否则 SUFFICIENT。
 * 说明：选区文本只是任务上下文，不自动等于充分证据；只有进入证据包的分块/知识/关系才参与判定。
 */
@Component
public class EvidenceAssessor {

    private static final List<String> PROJECT_DATA_KEYWORDS = List.of(
            "数量", "多少", "几篇", "几个", "几项", "清单", "列表", "列出", "有哪些", "包含哪些", "统计");

    private static final List<String> ACADEMIC_KEYWORDS = List.of(
            "原因", "为什么", "评价", "影响", "结论", "方法", "比较", "对比", "分析",
            "如何", "怎么", "原理", "证明", "观点");

    private static final String PROJECT_OVERVIEW_PREFIX = "项目数据概览";
    private static final String USER_OVERVIEW_PREFIX = "用户数据概览";

    public EvidenceAssessment assess(EvidenceFacts facts, TaskPolicy policy, EvidenceBudgetProfile profile) {
        TaskPolicy effectivePolicy = policy == null ? TaskPolicy.QA_DEFAULT : policy;
        EvidenceBudgetProfile effectiveProfile = profile;
        int minHits = Math.max(1, effectiveProfile == null ? 1 : effectiveProfile.minHits());
        double minScore = effectiveProfile == null ? 0d : effectiveProfile.minScore();

        int evidenceCount = facts.evidenceCount();
        int chunkCount = facts.chunkCount();
        int knowledgeCount = facts.knowledgeCount();
        int relationCount = facts.relationCount();
        int relationEvidenceCount = facts.relationEvidenceCount();
        boolean hasAny = evidenceCount > 0;
        boolean hasOverview = !facts.overviewText().isBlank();
        boolean retrievalSucceeded = facts.candidateCount() > 0 || hasOverview;
        boolean citationAvailable = chunkCount > 0 || relationCount > 0;
        boolean conflictDetected = facts.conflictDetected();
        boolean budgetTruncated = facts.truncated() || facts.budgetExhausted();

        // 1) 完全无可用证据且无概览
        if (!hasAny && !hasOverview) {
            return new EvidenceAssessment(EvidenceStatus.INSUFFICIENT, 0, chunkCount, knowledgeCount,
                    relationCount, relationEvidenceCount, false, false, conflictDetected, budgetTruncated,
                    List.of(EvidenceAssessment.REASON_NO_EVIDENCE),
                    List.of(EvidenceAssessment.MISSING_ANY_EVIDENCE), EvidenceAssessment.VERSION);
        }

        // 2) 项目数据查询：概览必须来自当前用户有权访问的项目/用户数据，且问题仅询问数量/清单/状态
        if (isProjectDataQuery(facts.userQuestion()) && isCountsOverview(facts.overviewText())) {
            return new EvidenceAssessment(EvidenceStatus.SUFFICIENT, evidenceCount, chunkCount,
                    knowledgeCount, relationCount, relationEvidenceCount, true, citationAvailable,
                    conflictDetected, budgetTruncated, List.of(), List.of(), EvidenceAssessment.VERSION);
        }

        // 3) 任务要求原文证据：chunk 数量或最高分不达标
        boolean originalSatisfied = chunkCount >= minHits && facts.topChunkScore() >= minScore;
        if (effectivePolicy.requiresOriginalEvidence() && !originalSatisfied) {
            List<String> reasons = new ArrayList<>();
            if (chunkCount == 0) {
                reasons.add(EvidenceAssessment.REASON_NO_ORIGINAL_CHUNK);
            } else if (chunkCount < minHits) {
                reasons.add(EvidenceAssessment.REASON_NOT_ENOUGH_CHUNKS);
            }
            if (chunkCount > 0 && facts.topChunkScore() < minScore) {
                reasons.add(EvidenceAssessment.REASON_LOW_CHUNK_SCORE);
            }
            return new EvidenceAssessment(EvidenceStatus.INSUFFICIENT, evidenceCount, chunkCount,
                    knowledgeCount, relationCount, relationEvidenceCount, retrievalSucceeded,
                    citationAvailable, conflictDetected, budgetTruncated, reasons,
                    List.of(EvidenceAssessment.MISSING_ORIGINAL_CHUNK), EvidenceAssessment.VERSION);
        }

        // 4) 有可用证据且满足任务约束：冲突或截断保守判 PARTIAL
        List<String> partialReasons = new ArrayList<>();
        if (conflictDetected) {
            partialReasons.add(EvidenceAssessment.REASON_CONFLICT);
        }
        if (budgetTruncated) {
            partialReasons.add(EvidenceAssessment.REASON_BUDGET_TRUNCATED);
        }
        EvidenceStatus status = partialReasons.isEmpty() ? EvidenceStatus.SUFFICIENT : EvidenceStatus.PARTIAL;
        return new EvidenceAssessment(status, evidenceCount, chunkCount, knowledgeCount,
                relationCount, relationEvidenceCount, retrievalSucceeded, citationAvailable,
                conflictDetected, budgetTruncated, partialReasons, List.of(),
                EvidenceAssessment.VERSION);
    }

    /** 项目数据查询判定：含数量/清单词且不含原因/评价/学术结论词 */
    static boolean isProjectDataQuery(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        return containsAny(question, PROJECT_DATA_KEYWORDS) && !containsAny(question, ACADEMIC_KEYWORDS);
    }

    /** 仅 ToolRegistry 生成的“项目数据概览/用户数据概览”可作为 E4 业务数据证据（已按当前用户权限范围构造） */
    static boolean isCountsOverview(String overview) {
        if (overview == null) {
            return false;
        }
        String trimmed = overview.trim();
        return trimmed.startsWith(PROJECT_OVERVIEW_PREFIX) || trimmed.startsWith(USER_OVERVIEW_PREFIX);
    }

    private static boolean containsAny(String text, List<String> words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
