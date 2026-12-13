package com.researchos.graph;

import com.researchos.knowledge.KnowledgeEvidenceTypes;

import java.util.Locale;
import java.util.Set;

/**
 * 知识关系类型注册表。
 *
 * <p>覆盖研究、引用、属于、解决、基于、改进、扩展、结合、替代、使用、
 * 输入、输出、经过、评价、得到、支持、反驳、验证、限制、来源于、推导出等语义。
 * 关系始终保留方向：source → target。AI 推荐只允许提示词已约束的 7 种关系，
 * 统一数据底座接受更完整的科研关系集合，供导入与后续图谱视图使用。</p>
 */
public final class KnowledgeRelationTypes {

    /** 未指定类型时的默认值，与历史行为保持一致 */
    public static final String DEFAULT = "RELATED_TO";

    private static final Set<String> AI_SUGGESTIBLE = Set.of(
            "PREREQUISITE", "EXTENDS", "SUPPORTS", "CONTRASTS", "CAUSES", "APPLIES_TO", "PART_OF");

    private static final Set<String> ALL = Set.of(
            // 通用与既有关系
            "RELATED_TO", "PREREQUISITE", "EXTENDS", "SUPPORTS", "CONTRASTS",
            "CAUSES", "APPLIES_TO", "PART_OF",
            // 文献知识：研究、引用、解决、基于
            "RESEARCHES", "CITES", "SOLVES", "BASED_ON",
            // 技术方法：改进、结合、替代、比较、包含
            "IMPROVES", "COMBINES", "REPLACES", "COMPARES", "CONTAINS",
            // 实验过程：使用、输入、输出、经过、评价、得到
            "USES", "INPUT_TO", "OUTPUTS", "PROCESSED_BY", "EVALUATES", "YIELDS",
            // 结论证据：反驳、验证、限制、来源于、推导出
            "REFUTES", "VERIFIES", "LIMITS", "DERIVED_FROM", "DERIVES");

    private KnowledgeRelationTypes() {
    }

    /** 统一数据底座支持的关系类型 */
    public static Set<String> all() {
        return ALL;
    }

    /** AI 关系推荐提示词允许输出的关系类型 */
    public static Set<String> aiSuggestible() {
        return AI_SUGGESTIBLE;
    }

    public static boolean isValid(String type) {
        return type != null && ALL.contains(type);
    }

    /** 归一化为大写并校验，未知类型回落到 fallback */
    public static String normalize(String type, String fallback) {
        if (type == null || type.isBlank()) {
            return fallback;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        return ALL.contains(upper) ? upper : fallback;
    }

    /** 模型输出归一化：未知类型返回 null，由调用方丢弃该候选 */
    public static String normalizeAiType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        return AI_SUGGESTIBLE.contains(upper) ? upper : null;
    }

    /** 判断方式：EXPLICIT=原文明确陈述，INFERRED=AI 归纳推断 */
    public static boolean isJudgmentType(String type) {
        return KnowledgeEvidenceTypes.isJudgmentType(type);
    }

    public static String normalizeJudgmentType(String type) {
        return KnowledgeEvidenceTypes.normalizeJudgment(type);
    }
}
