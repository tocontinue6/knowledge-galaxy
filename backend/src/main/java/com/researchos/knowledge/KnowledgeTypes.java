package com.researchos.knowledge;

import java.util.Locale;
import java.util.Set;

/**
 * 知识实体类型注册表。
 *
 * <p>实体类型同时用于知识条目、图谱导入与图谱视图归属判断。集中在这里维护，
 * 避免在知识服务、抽取服务、导入服务和前端之间重复硬编码类型清单。</p>
 *
 * <p>EXTRACTION_TYPES 只描述抽取提示词当前允许输出的 11 种类型；
 * ALL 是统一数据底座支持的完整类型集合，后续可继续扩展。</p>
 */
public final class KnowledgeTypes {

    /** 手工创建未指定类型时的默认值，与历史行为保持一致 */
    public static final String DEFAULT_NODE = "FINDING";
    /** AI 抽取未指定或输出未知类型时的默认值，与 knowledge-extract.md 保持一致 */
    public static final String DEFAULT_EXTRACTION = "CONCEPT";

    private static final Set<String> EXTRACTION_TYPES = Set.of(
            "RESEARCH_PROBLEM", "BACKGROUND", "CONCEPT", "METHOD", "DATASET",
            "DATA_PROCESSING", "EXPERIMENT", "METRIC", "FINDING", "CONTRIBUTION", "LIMITATION");

    private static final Set<String> ALL = Set.of(
            // 文献知识：论文、研究领域/主题/问题/背景/假设/目标/贡献
            "PAPER", "RESEARCH_FIELD", "RESEARCH_TOPIC", "RESEARCH_PROBLEM", "QUESTION",
            "BACKGROUND", "HYPOTHESIS", "RESEARCH_GOAL", "CONTRIBUTION",
            // 理论与概念
            "CONCEPT", "THEORY", "FORMULA",
            // 技术方法：算法、模型、网络结构、模块、优化、损失、训练、特征
            "METHOD", "ALGORITHM", "MODEL", "NETWORK_STRUCTURE", "TECH_MODULE",
            "OPTIMIZATION_STRATEGY", "LOSS_FUNCTION", "TRAINING_METHOD", "FEATURE_EXTRACTION",
            // 实验过程：数据来源、采集、处理、划分、配置、模型、指标、结果
            "DATASET", "DATA", "DATA_SOURCE", "DATA_COLLECTION", "DATA_PROCESSING",
            "DATA_SPLIT", "EXPERIMENT", "EXPERIMENT_CONFIG", "EXPERIMENT_MODEL",
            "EXPERIMENT_RESULT", "METRIC",
            // 结论证据：发现、结论、局限、未来方向
            "FINDING", "RESEARCH_CONCLUSION", "LIMITATION", "FUTURE_DIRECTION",
            // 其他
            "NOTE");

    private KnowledgeTypes() {
    }

    /** 统一数据底座支持的完整实体类型集合 */
    public static Set<String> all() {
        return ALL;
    }

    /** 抽取提示词当前允许的实体类型集合 */
    public static Set<String> extractionTypes() {
        return EXTRACTION_TYPES;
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

    /**
     * 抽取结果归一化：兼容旧提示词输出的 DATA（统一归入 DATASET），
     * 其余未知类型回落到 CONCEPT。
     */
    public static String normalizeExtraction(String type) {
        if (type == null || type.isBlank()) {
            return DEFAULT_EXTRACTION;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        if ("DATA".equals(upper)) {
            return "DATASET";
        }
        return EXTRACTION_TYPES.contains(upper) ? upper : DEFAULT_EXTRACTION;
    }
}
