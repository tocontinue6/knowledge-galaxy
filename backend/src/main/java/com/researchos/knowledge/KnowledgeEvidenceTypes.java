package com.researchos.knowledge;

import java.util.Locale;
import java.util.Set;

/**
 * 论文提及与原文证据类型注册表。
 *
 * <p>同一张来源表承载两类记录：知识实体的论文提及（Paper Mention）与
 * 知识关系的原文证据（Evidence）。这里集中维护提及类型、证据类型与判断方式，
 * 避免各服务重复硬编码。</p>
 */
public final class KnowledgeEvidenceTypes {

    /** 判断方式：原文明确陈述 */
    public static final String JUDGMENT_EXPLICIT = "EXPLICIT";
    /** 判断方式：AI 归纳推断 */
    public static final String JUDGMENT_INFERRED = "INFERRED";

    private static final Set<String> JUDGMENT_TYPES = Set.of(JUDGMENT_EXPLICIT, JUDGMENT_INFERRED);

    private static final Set<String> EVIDENCE_TYPES = Set.of(
            JUDGMENT_EXPLICIT, JUDGMENT_INFERRED, "RESULT", "QUOTE");

    private static final Set<String> MENTION_TYPES = Set.of(
            "DEFINITION", "USAGE", "RESULT", "SUPPORT", "REFUTE", "CONTEXT");

    private KnowledgeEvidenceTypes() {
    }

    public static boolean isJudgmentType(String type) {
        return type != null && JUDGMENT_TYPES.contains(type);
    }

    /** 判断方式归一化，未知返回 null */
    public static String normalizeJudgment(String type) {
        return normalize(type, JUDGMENT_TYPES);
    }

    /** 证据类型归一化，未知返回 null */
    public static String normalizeEvidence(String type) {
        return normalize(type, EVIDENCE_TYPES);
    }

    /** 提及类型归一化，未知返回 null */
    public static String normalizeMention(String type) {
        return normalize(type, MENTION_TYPES);
    }

    private static String normalize(String type, Set<String> allowed) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        return allowed.contains(upper) ? upper : null;
    }
}
