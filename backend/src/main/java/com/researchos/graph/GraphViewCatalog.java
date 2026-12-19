package com.researchos.graph;

import com.researchos.knowledge.KnowledgeTypes;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 图谱视图与实体类型、关系类型的映射注册表。
 *
 * <p>视图只负责筛选与展示规则：节点通过实体类型归属到多个视图，
 * 关系通过关系语义归属到多个视图，因此同一实体在四种图谱中共享同一个 ID。
 * 综合探索不设限制，返回统一数据底座的全部类型。</p>
 */
public final class GraphViewCatalog {

    private static final Map<GraphViewType, Set<String>> KNOWLEDGE_TYPES;
    private static final Map<GraphViewType, Set<String>> RELATION_TYPES;

    static {
        Map<GraphViewType, Set<String>> knowledge = new EnumMap<>(GraphViewType.class);
        knowledge.put(GraphViewType.OVERVIEW, KnowledgeTypes.all());
        knowledge.put(GraphViewType.LITERATURE, Set.of(
                "PAPER", "RESEARCH_FIELD", "RESEARCH_TOPIC", "RESEARCH_PROBLEM", "QUESTION",
                "BACKGROUND", "HYPOTHESIS", "RESEARCH_GOAL", "CONTRIBUTION",
                "CONCEPT", "THEORY", "LIMITATION"));
        knowledge.put(GraphViewType.EXPERIMENT, Set.of(
                "PAPER", "DATASET", "DATA", "DATA_SOURCE", "DATA_COLLECTION", "DATA_PROCESSING",
                "DATA_SPLIT", "EXPERIMENT", "EXPERIMENT_CONFIG", "EXPERIMENT_MODEL",
                "EXPERIMENT_RESULT", "METRIC"));
        knowledge.put(GraphViewType.METHOD, Set.of(
                "PAPER", "CONCEPT", "THEORY", "FORMULA", "METHOD", "ALGORITHM", "MODEL",
                "NETWORK_STRUCTURE", "TECH_MODULE", "OPTIMIZATION_STRATEGY", "LOSS_FUNCTION",
                "TRAINING_METHOD", "FEATURE_EXTRACTION"));
        knowledge.put(GraphViewType.CONCLUSION, Set.of(
                "PAPER", "RESEARCH_PROBLEM", "HYPOTHESIS", "EXPERIMENT_RESULT", "METRIC",
                "FINDING", "RESEARCH_CONCLUSION", "LIMITATION", "FUTURE_DIRECTION"));
        KNOWLEDGE_TYPES = Collections.unmodifiableMap(knowledge);

        // 旧五视图仅作历史接口兼容保留；OVERVIEW 读取受控六类与历史旧类型的并集，避免旧数据丢失
        Map<GraphViewType, Set<String>> relations = new EnumMap<>(GraphViewType.class);
        relations.put(GraphViewType.OVERVIEW, KnowledgeRelationTypes.readableTypes());
        relations.put(GraphViewType.LITERATURE, Set.of(
                "RELATED_TO", "RESEARCHES", "CITES", "PART_OF", "SOLVES", "BASED_ON",
                "EXTENDS", "PREREQUISITE"));
        relations.put(GraphViewType.EXPERIMENT, Set.of(
                "DERIVED_FROM", "PROCESSED_BY", "INPUT_TO", "OUTPUTS", "USES", "EVALUATES",
                "YIELDS", "CONTAINS", "PART_OF"));
        relations.put(GraphViewType.METHOD, Set.of(
                "BASED_ON", "IMPROVES", "EXTENDS", "COMBINES", "REPLACES", "USES", "COMPARES",
                "CONTAINS", "PART_OF", "PREREQUISITE", "APPLIES_TO"));
        relations.put(GraphViewType.CONCLUSION, Set.of(
                "SUPPORTS", "SUPPORTS_CONCLUSION", "REFUTES", "VERIFIES", "LIMITS",
                "DERIVED_FROM", "DERIVES", "CONTRASTS", "CAUSES"));
        RELATION_TYPES = Collections.unmodifiableMap(relations);
    }

    private GraphViewCatalog() {
    }

    /** 视图包含的实体类型；未知视图返回空集合 */
    public static Set<String> knowledgeTypes(GraphViewType view) {
        return KNOWLEDGE_TYPES.getOrDefault(view, Set.of());
    }

    /** 视图包含的关系类型；未知视图返回空集合 */
    public static Set<String> relationTypes(GraphViewType view) {
        return RELATION_TYPES.getOrDefault(view, Set.of());
    }

    public static boolean coversKnowledge(GraphViewType view, String knowledgeType) {
        return knowledgeType != null && knowledgeTypes(view).contains(knowledgeType);
    }

    public static boolean coversRelation(GraphViewType view, String relationType) {
        return relationType != null && relationTypes(view).contains(relationType);
    }

    /**
     * 实体类型出现的专业视图集合（不含综合探索），用于跨图谱跳转时提示可去往的视图。
     */
    public static Set<GraphViewType> professionalViewsOfKnowledge(String knowledgeType) {
        Set<GraphViewType> views = EnumSet.noneOf(GraphViewType.class);
        if (knowledgeType == null) {
            return views;
        }
        for (GraphViewType view : GraphViewType.values()) {
            if (view != GraphViewType.OVERVIEW && coversKnowledge(view, knowledgeType)) {
                views.add(view);
            }
        }
        return views;
    }

    /** 关系类型出现的专业视图集合（不含综合探索） */
    public static Set<GraphViewType> professionalViewsOfRelation(String relationType) {
        Set<GraphViewType> views = EnumSet.noneOf(GraphViewType.class);
        if (relationType == null) {
            return views;
        }
        for (GraphViewType view : GraphViewType.values()) {
            if (view != GraphViewType.OVERVIEW && coversRelation(view, relationType)) {
                views.add(view);
            }
        }
        return views;
    }
}
