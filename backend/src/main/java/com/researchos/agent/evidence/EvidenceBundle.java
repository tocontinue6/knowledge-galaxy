package com.researchos.agent.evidence;

import java.util.List;
import java.util.Map;

/**
 * 融合后的证据包：有序证据、四类计数、引用编号类型、截断与充分性标记。
 * refKinds 保存 [n] 编号对应的证据类型，供服务端校验"原文事实"是否有分块依据。
 */
public record EvidenceBundle(List<EvidenceItem> items, Map<String, Integer> counts,
                             Map<Integer, EvidenceItem.Kind> refKinds, boolean truncated,
                             boolean budgetExhausted, boolean insufficient,
                             List<Conflict> conflicts, String context) {

    public EvidenceBundle {
        items = items == null ? List.of() : List.copyOf(items);
        counts = counts == null ? Map.of() : Map.copyOf(counts);
        refKinds = refKinds == null ? Map.of() : Map.copyOf(refKinds);
        conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        context = context == null ? "" : context;
    }

    public static EvidenceBundle empty() {
        return new EvidenceBundle(List.of(), Map.of(), Map.of(), false, false, true,
                List.of(), "");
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

    /** 冲突信号：同一对实体存在方向相反的两条关系；不依赖关系类型枚举 */
    public record Conflict(String pairKey, String leftTitle, String rightTitle,
                           String leftType, String rightType) {
    }
}
