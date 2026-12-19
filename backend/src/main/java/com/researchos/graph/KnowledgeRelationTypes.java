package com.researchos.graph;

import com.researchos.knowledge.KnowledgeEvidenceTypes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 单篇论文知识图谱受控关系注册表（《单篇研究论文知识图谱设计规范 V1.0》§6、V2.0 §3）。
 *
 * <p>新版只保留两类关系：</p>
 * <ul>
 *   <li>层级归属（HIERARCHY）：论文 → 四大板块 → 具体知识 → 更深层知识，只表达结构归属；</li>
 *   <li>重要语义关联（SEMANTIC）：受控六类——支撑、使用、验证、支持、改进、比较。</li>
 * </ul>
 *
 * <p>关系类型集中定义，禁止在新版解析输出、DTO 校验与前端散落硬编码。
 * 旧 28 类关系不再作为可写类型或 AI 输出类型，仅保留展示标签用于兼容读取历史记录。</p>
 */
public final class KnowledgeRelationTypes {

    public enum Category {
        HIERARCHY,
        SEMANTIC
    }

    public record Definition(String code, String label, Category category, boolean directed, String description) {
    }

    /** 关系模型标记：CONTROLLED=新版受控语义关联，LEGACY=旧多图谱关系（仅兼容保留） */
    public static final String MODEL_CONTROLLED = "CONTROLLED";
    public static final String MODEL_LEGACY = "LEGACY";

    public static final String HIERARCHY_CODE = "HIERARCHY";

    public static final Definition HIERARCHY = new Definition(
            HIERARCHY_CODE,
            "层级归属",
            Category.HIERARCHY,
            true,
            "论文包含四个一级板块，板块包含具体知识，知识可继续包含子知识。");

    public static final String SUPPORTS = "SUPPORTS";
    public static final String USES = "USES";
    public static final String VERIFIES = "VERIFIES";
    public static final String SUPPORTS_CONCLUSION = "SUPPORTS_CONCLUSION";
    public static final String IMPROVES = "IMPROVES";
    public static final String COMPARES = "COMPARES";

    private static final List<Definition> SEMANTIC_DEFINITIONS = List.of(
            new Definition(SUPPORTS, "支撑", Category.SEMANTIC, true,
                    "理论或已有技术为方法提供依据。"),
            new Definition(USES, "使用", Category.SEMANTIC, true,
                    "方法、模型或模块用于某项实验或流程。"),
            new Definition(VERIFIES, "验证", Category.SEMANTIC, true,
                    "实验验证某方法、模型或模块。"),
            new Definition(SUPPORTS_CONCLUSION, "支持", Category.SEMANTIC, true,
                    "实验结果支持某项研究发现或结论。"),
            new Definition(IMPROVES, "改进", Category.SEMANTIC, true,
                    "作者明确说明改进已有方法。"),
            new Definition(COMPARES, "比较", Category.SEMANTIC, false,
                    "论文明确进行比较，通常不强调方向。"));

    private static final List<Definition> CONTROLLED_DEFINITIONS;
    private static final Map<String, Definition> SEMANTIC_BY_CODE;
    private static final Set<String> SEMANTIC_CODES;

    /**
     * 旧 28 类关系展示标签：仅用于兼容读取历史记录，禁止用于新写入、AI 输出与新版前端硬编码。
     */
    private static final Map<String, String> LEGACY_LABELS;

    static {
        Map<String, Definition> semantic = new LinkedHashMap<>();
        for (Definition definition : SEMANTIC_DEFINITIONS) {
            semantic.put(definition.code(), definition);
        }
        SEMANTIC_BY_CODE = Map.copyOf(semantic);
        SEMANTIC_CODES = Set.copyOf(semantic.keySet());

        List<Definition> controlled = new ArrayList<>();
        controlled.add(HIERARCHY);
        controlled.addAll(SEMANTIC_DEFINITIONS);
        CONTROLLED_DEFINITIONS = List.copyOf(controlled);

        Map<String, String> legacy = new LinkedHashMap<>();
        legacy.put("RELATED_TO", "相关");
        legacy.put("PREREQUISITE", "前置知识");
        legacy.put("EXTENDS", "扩展");
        legacy.put("SUPPORTS", "支持");
        legacy.put("CONTRASTS", "冲突");
        legacy.put("CAUSES", "导致");
        legacy.put("APPLIES_TO", "应用于");
        legacy.put("PART_OF", "属于");
        legacy.put("RESEARCHES", "研究");
        legacy.put("CITES", "引用");
        legacy.put("SOLVES", "解决");
        legacy.put("BASED_ON", "基于");
        legacy.put("IMPROVES", "改进");
        legacy.put("COMBINES", "结合");
        legacy.put("REPLACES", "替代");
        legacy.put("USES", "使用");
        legacy.put("INPUT_TO", "输入");
        legacy.put("OUTPUTS", "输出");
        legacy.put("PROCESSED_BY", "经过");
        legacy.put("EVALUATES", "评价");
        legacy.put("YIELDS", "得到");
        legacy.put("REFUTES", "反驳");
        legacy.put("VERIFIES", "验证");
        legacy.put("LIMITS", "限制");
        legacy.put("DERIVED_FROM", "来源于");
        legacy.put("DERIVES", "推导出");
        legacy.put("COMPARES", "比较");
        legacy.put("CONTAINS", "包含");
        LEGACY_LABELS = Map.copyOf(legacy);
    }

    private KnowledgeRelationTypes() {
    }

    /** 受控关系全集：层级归属 + 六类重要语义关联（不含兼容旧类型） */
    public static List<Definition> controlledDefinitions() {
        return CONTROLLED_DEFINITIONS;
    }

    /** 受控六类重要语义关联 */
    public static List<Definition> semanticDefinitions() {
        return SEMANTIC_DEFINITIONS;
    }

    public static Set<String> semanticCodes() {
        return SEMANTIC_CODES;
    }

    public static boolean isControlledSemantic(String type) {
        return normalizeSemantic(type) != null;
    }

    /** 新写入与新版 AI 输出只接受六类受控语义关联，未知/旧类型返回 null，由调用方拒绝或丢弃 */
    public static String normalizeSemantic(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        return SEMANTIC_BY_CODE.containsKey(upper) ? upper : null;
    }

    /** 新版 AI 关系输出归一化：只允许受控六类关系 */
    public static String normalizeAiType(String type) {
        return normalizeSemantic(type);
    }

    /**
     * 读取兼容：新版受控类型与历史旧类型都允许作为查询过滤与展示输入，
     * 不代表允许新写入。旧数据仍保留原类型，不强行转换为新六类。
     */
    public static boolean isReadable(String type) {
        if (type == null || type.isBlank()) {
            return false;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        return SEMANTIC_BY_CODE.containsKey(upper) || LEGACY_LABELS.containsKey(upper);
    }

    /** 旧图谱兼容查询使用的可读类型集合：受控六类 + 历史旧类型 */
    public static Set<String> readableTypes() {
        Set<String> types = new LinkedHashSet<>(LEGACY_LABELS.keySet());
        types.addAll(SEMANTIC_CODES);
        return Set.copyOf(types);
    }

    public static boolean isLegacyType(String type) {
        if (type == null || type.isBlank()) {
            return false;
        }
        return LEGACY_LABELS.containsKey(type.trim().toUpperCase(Locale.ROOT));
    }

    /** 按关系模型解析中文标签：受控记录使用新语义标签，旧记录使用兼容标签 */
    public static String labelOf(String type, String relationModel) {
        if (type == null || type.isBlank()) {
            return "";
        }
        String code = type.trim().toUpperCase(Locale.ROOT);
        if (MODEL_CONTROLLED.equalsIgnoreCase(relationModel)) {
            Definition definition = SEMANTIC_BY_CODE.get(code);
            if (definition != null) {
                return definition.label();
            }
        }
        String legacyLabel = LEGACY_LABELS.get(code);
        if (legacyLabel != null) {
            return legacyLabel;
        }
        Definition definition = SEMANTIC_BY_CODE.get(code);
        return definition != null ? definition.label() : code;
    }

    /** 按关系模型解析关系类别：HIERARCHY / SEMANTIC / LEGACY */
    public static String kindOf(String type, String relationModel) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String code = type.trim().toUpperCase(Locale.ROOT);
        if (MODEL_CONTROLLED.equalsIgnoreCase(relationModel)) {
            return SEMANTIC_BY_CODE.containsKey(code) ? Category.SEMANTIC.name() : null;
        }
        if (HIERARCHY_CODE.equals(code)) {
            return Category.HIERARCHY.name();
        }
        return "LEGACY";
    }

    /** 判断方式：EXPLICIT=原文明确陈述，INFERRED=AI 归纳推断 */
    public static boolean isJudgmentType(String type) {
        return KnowledgeEvidenceTypes.isJudgmentType(type);
    }

    public static String normalizeJudgmentType(String type) {
        return KnowledgeEvidenceTypes.normalizeJudgment(type);
    }
}
