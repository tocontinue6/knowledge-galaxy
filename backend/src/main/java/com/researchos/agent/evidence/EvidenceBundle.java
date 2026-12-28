package com.researchos.agent.evidence;

import java.util.List;
import java.util.Map;

/**
 * 融合后的证据包：有序证据、四类计数、引用编号类型、截断标记与充分性评估。
 * refKinds 保存 [n] 编号对应的证据类型，供服务端校验"原文事实"是否有分块依据。
 * insufficient 为评估状态的派生值（status == INSUFFICIENT），不单独存储、不单独计算。
 */
public record EvidenceBundle(List<EvidenceItem> items, Map<String, Integer> counts,
                             Map<Integer, EvidenceItem.Kind> refKinds, boolean truncated,
                             boolean budgetExhausted, EvidenceAssessment assessment,
                             List<Conflict> conflicts, String context) {

    public EvidenceBundle {
        items = items == null ? List.of() : List.copyOf(items);
        counts = counts == null ? Map.of() : Map.copyOf(counts);
        refKinds = refKinds == null ? Map.of() : Map.copyOf(refKinds);
        conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        context = context == null ? "" : context;
        assessment = assessment == null ? EvidenceAssessment.emptyInsufficient() : assessment;
    }

    /** 兼容旧构造（历史测试/旧调用）：按旧 insufficient 布尔值换算评估状态 */
    public EvidenceBundle(List<EvidenceItem> items, Map<String, Integer> counts,
                          Map<Integer, EvidenceItem.Kind> refKinds, boolean truncated,
                          boolean budgetExhausted, boolean insufficient, List<Conflict> conflicts,
                          String context) {
        this(items, counts, refKinds, truncated, budgetExhausted,
                legacyAssessment(items, counts, truncated, budgetExhausted, insufficient, conflicts),
                conflicts, context);
    }

    public static EvidenceBundle empty() {
        return new EvidenceBundle(List.of(), Map.of(), Map.of(), false, false,
                EvidenceAssessment.emptyInsufficient(), List.of(), "");
    }

    public boolean insufficient() {
        return assessment.insufficient();
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public int count(String key) {
        return counts.getOrDefault(key, 0);
    }

    /** [n] 编号对应的证据类型；未知返回 null */
    public EvidenceItem.Kind kindOf(int ref) {
        return refKinds.get(ref);
    }

    public List<EvidenceItem> ofKind(EvidenceItem.Kind kind) {
        return items.stream().filter(item -> item.kind() == kind).toList();
    }

    private static EvidenceAssessment legacyAssessment(List<EvidenceItem> items,
                                                      Map<String, Integer> counts, boolean truncated,
                                                      boolean budgetExhausted, boolean insufficient,
                                                      List<Conflict> conflicts) {
        Map<String, Integer> safeCounts = counts == null ? Map.of() : counts;
        int chunk = safeCounts.getOrDefault("chunk", 0);
        int knowledge = safeCounts.getOrDefault("knowledge", 0);
        int relation = safeCounts.getOrDefault("relation", 0);
        int relationEvidence = safeCounts.getOrDefault("relationEvidence", 0);
        int evidenceCount = items == null ? 0 : items.size();
        boolean conflictDetected = conflicts != null && !conflicts.isEmpty();
        boolean budgetTruncated = truncated || budgetExhausted;
        List<String> reasons = new java.util.ArrayList<>();
        if (insufficient) {
            reasons.add(EvidenceAssessment.REASON_NO_ORIGINAL_CHUNK);
        } else {
            if (conflictDetected) {
                reasons.add(EvidenceAssessment.REASON_CONFLICT);
            }
            if (budgetTruncated) {
                reasons.add(EvidenceAssessment.REASON_BUDGET_TRUNCATED);
            }
        }
        EvidenceStatus status = insufficient ? EvidenceStatus.INSUFFICIENT
                : (reasons.isEmpty() ? EvidenceStatus.SUFFICIENT : EvidenceStatus.PARTIAL);
        return new EvidenceAssessment(status, evidenceCount, chunk, knowledge, relation,
                relationEvidence, evidenceCount > 0 || chunk + knowledge + relation + relationEvidence > 0,
                chunk > 0 || relation > 0, conflictDetected, budgetTruncated, reasons,
                insufficient ? List.of(EvidenceAssessment.MISSING_ORIGINAL_CHUNK) : List.of(),
                EvidenceAssessment.VERSION);
    }

    /** 冲突信号：同一对实体存在方向相反的两条关系；不依赖关系类型枚举 */
    public record Conflict(String pairKey, String leftTitle, String rightTitle,
                           String leftType, String rightType) {
    }
}
