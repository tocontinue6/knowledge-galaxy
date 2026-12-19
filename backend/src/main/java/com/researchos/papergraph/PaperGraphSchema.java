package com.researchos.papergraph;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 单篇论文知识图谱受控结构注册表（《单篇研究论文知识图谱设计规范 V1.0》§5、§6）。
 *
 * <p>集中维护四大板块、板块内知识类型、方法性质、陈述性质与证据类型，
 * 避免提示词、解析服务、校验逻辑与后续页面各自硬编码。</p>
 */
public final class PaperGraphSchema {

    public static final String BOARD_BACKGROUND = "BACKGROUND";
    public static final String BOARD_METHOD = "METHOD";
    public static final String BOARD_EXPERIMENT = "EXPERIMENT";
    public static final String BOARD_LIMITATION = "LIMITATION";

    public static final String TYPE_PAPER = "PAPER";
    public static final String TYPE_BOARD = "BOARD";
    public static final String TYPE_BACKGROUND = "BACKGROUND";
    public static final String TYPE_PROBLEM = "PROBLEM";
    public static final String TYPE_MOTIVATION = "MOTIVATION";
    public static final String TYPE_THEORY = "THEORY";
    public static final String TYPE_CONCEPT = "CONCEPT";
    public static final String TYPE_THEORY_APPLICATION = "THEORY_APPLICATION";
    public static final String TYPE_EXISTING_METHOD = "EXISTING_METHOD";
    public static final String TYPE_METHOD = "METHOD";
    public static final String TYPE_MODEL = "MODEL";
    public static final String TYPE_MODEL_MODULE = "MODEL_MODULE";
    public static final String TYPE_ALGORITHM = "ALGORITHM";
    public static final String TYPE_ALGORITHM_STEP = "ALGORITHM_STEP";
    public static final String TYPE_MECHANISM = "MECHANISM";
    public static final String TYPE_DATA_PROCESSING = "DATA_PROCESSING";
    public static final String TYPE_DATA_OPERATION = "DATA_OPERATION";
    public static final String TYPE_IMPROVEMENT = "IMPROVEMENT";
    public static final String TYPE_EXPERIMENT = "EXPERIMENT";
    public static final String TYPE_DATASET = "DATASET";
    public static final String TYPE_METRIC = "METRIC";
    public static final String TYPE_FINDING = "FINDING";
    public static final String TYPE_CONCLUSION = "CONCLUSION";
    public static final String TYPE_LIMITATION = "LIMITATION";
    public static final String TYPE_FUTURE_DIRECTION = "FUTURE_DIRECTION";

    public static final String CLAIM_AUTHOR = "AUTHOR_EXPLICIT";
    public static final String CLAIM_AI = "AI_ANALYSIS";

    public static final String METHOD_ORIGINAL = "ORIGINAL";
    public static final String METHOD_IMPROVED = "IMPROVED";
    public static final String METHOD_ADOPTED = "ADOPTED";
    public static final String METHOD_REFERENCED = "REFERENCED";

    public static final String EVIDENCE_DIRECT = "DIRECT";
    public static final String EVIDENCE_INFERRED = "INFERRED";

    public static final String SOURCE_PARAGRAPH = "PARAGRAPH";
    public static final String SOURCE_FIGURE = "FIGURE";
    public static final String SOURCE_TABLE = "TABLE";
    public static final String SOURCE_FORMULA = "FORMULA";

    public static final String LEVEL_SUPPORTED = "SUPPORTED";
    public static final String LEVEL_TO_VERIFY = "TO_VERIFY";

    public record BoardDefinition(String code, String label, String description,
                                  Set<String> knowledgeTypes, String defaultKnowledgeType) {
    }

    private static final List<BoardDefinition> BOARDS = List.of(
            new BoardDefinition(BOARD_BACKGROUND, "研究背景",
                    "领域发展现状、现有问题与挑战、研究动机与目标。",
                    Set.of(TYPE_BACKGROUND, TYPE_PROBLEM, TYPE_MOTIVATION), TYPE_BACKGROUND),
            new BoardDefinition(BOARD_METHOD, "研究方法",
                    "理论基础、已有方法与技术、核心研究方法、创新与改进。",
                    Set.of(TYPE_THEORY, TYPE_CONCEPT, TYPE_THEORY_APPLICATION, TYPE_EXISTING_METHOD,
                            TYPE_METHOD, TYPE_MODEL, TYPE_MODEL_MODULE, TYPE_ALGORITHM,
                            TYPE_ALGORITHM_STEP, TYPE_MECHANISM, TYPE_DATA_PROCESSING,
                            TYPE_DATA_OPERATION, TYPE_IMPROVEMENT), TYPE_METHOD),
            new BoardDefinition(BOARD_EXPERIMENT, "实验结果",
                    "以具体实验为组织单位，区分实验记录、实验发现与作者研究结论。",
                    Set.of(TYPE_EXPERIMENT, TYPE_DATASET, TYPE_METRIC, TYPE_FINDING, TYPE_CONCLUSION),
                    TYPE_EXPERIMENT),
            new BoardDefinition(BOARD_LIMITATION, "不足与局限",
                    "作者明确指出的局限，以及标注证据程度的 AI 分析。",
                    Set.of(TYPE_LIMITATION, TYPE_FUTURE_DIRECTION), TYPE_LIMITATION));

    private static final Map<String, BoardDefinition> BOARD_BY_CODE = new LinkedHashMap<>();
    private static final Set<String> METHOD_NATURE_TYPES = Set.of(
            TYPE_EXISTING_METHOD, TYPE_METHOD, TYPE_MODEL, TYPE_MODEL_MODULE,
            TYPE_ALGORITHM, TYPE_DATA_PROCESSING, TYPE_IMPROVEMENT);
    private static final Set<String> CLAIM_NATURES = Set.of(CLAIM_AUTHOR, CLAIM_AI);
    private static final Set<String> METHOD_NATURES = Set.of(
            METHOD_ORIGINAL, METHOD_IMPROVED, METHOD_ADOPTED, METHOD_REFERENCED);
    private static final Set<String> EVIDENCE_NATURES = Set.of(EVIDENCE_DIRECT, EVIDENCE_INFERRED);
    private static final Set<String> SOURCE_KINDS = Set.of(
            SOURCE_PARAGRAPH, SOURCE_FIGURE, SOURCE_TABLE, SOURCE_FORMULA);
    private static final Set<String> EVIDENCE_LEVELS = Set.of(LEVEL_SUPPORTED, LEVEL_TO_VERIFY);

    static {
        for (BoardDefinition board : BOARDS) {
            BOARD_BY_CODE.put(board.code(), board);
        }
    }

    private PaperGraphSchema() {
    }

    public static List<BoardDefinition> boards() {
        return BOARDS;
    }

    public static BoardDefinition board(String code) {
        if (code == null) {
            return null;
        }
        return BOARD_BY_CODE.get(code.trim().toUpperCase(Locale.ROOT));
    }

    public static String normalizeBoard(String code) {
        BoardDefinition definition = board(code);
        return definition == null ? null : definition.code();
    }

    public static boolean isBoard(String code) {
        return board(code) != null;
    }

    /** 知识类型必须归属当前板块；未知类型回落到板块默认类型，由调用方按需标记待确认 */
    public static String normalizeKnowledgeType(String board, String rawType) {
        BoardDefinition definition = board(board);
        if (definition == null) {
            return null;
        }
        if (rawType == null || rawType.isBlank()) {
            return definition.defaultKnowledgeType();
        }
        String upper = rawType.trim().toUpperCase(Locale.ROOT);
        return definition.knowledgeTypes().contains(upper) ? upper : definition.defaultKnowledgeType();
    }

    public static boolean isValidKnowledgeType(String board, String type) {
        BoardDefinition definition = board(board);
        return definition != null && type != null
                && definition.knowledgeTypes().contains(type.trim().toUpperCase(Locale.ROOT));
    }

    public static boolean requiresMethodNature(String knowledgeType) {
        return knowledgeType != null && METHOD_NATURE_TYPES.contains(knowledgeType);
    }

    public static String normalizeClaimNature(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (Set.of("AUTHOR", "AUTHOR_STATED", "AUTHOR_EXPLICIT", "EXPLICIT").contains(upper)) {
            return CLAIM_AUTHOR;
        }
        if (Set.of("AI", "AI_ANALYSIS", "AI_INFERRED", "INFERRED").contains(upper)) {
            return CLAIM_AI;
        }
        return fallback;
    }

    public static String normalizeMethodNature(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "ORIGINAL", "NEW", "PROPOSED", "ORIGINAL_PROPOSAL" -> METHOD_ORIGINAL;
            case "IMPROVED", "IMPROVE", "IMPROVEMENT", "EXTENDED" -> METHOD_IMPROVED;
            case "ADOPTED", "DIRECTLY_ADOPTED", "USED", "DIRECT" -> METHOD_ADOPTED;
            case "REFERENCED", "REFERENCE", "INSPIRED" -> METHOD_REFERENCED;
            default -> METHOD_NATURES.contains(upper) ? upper : null;
        };
    }

    public static String normalizeEvidenceNature(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (Set.of("DIRECT", "EXPLICIT", "QUOTE", "AUTHOR").contains(upper)) {
            return EVIDENCE_DIRECT;
        }
        if (Set.of("INFERRED", "REASONED", "DERIVED", "REASONING").contains(upper)) {
            return EVIDENCE_INFERRED;
        }
        return null;
    }

    public static String normalizeSourceKind(String raw) {
        if (raw == null || raw.isBlank()) {
            return SOURCE_PARAGRAPH;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (SOURCE_KINDS.contains(upper)) {
            return upper;
        }
        return switch (upper) {
            case "TEXT", "PARAGRAPH_TEXT", "SENTENCE" -> SOURCE_PARAGRAPH;
            case "FIGURE", "FIG", "IMAGE", "PICTURE" -> SOURCE_FIGURE;
            case "TABLE", "TAB" -> SOURCE_TABLE;
            case "FORMULA", "EQUATION", "EQ" -> SOURCE_FORMULA;
            default -> SOURCE_PARAGRAPH;
        };
    }

    public static String normalizeEvidenceLevel(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (EVIDENCE_LEVELS.contains(upper)) {
            return upper;
        }
        return switch (upper) {
            case "有证据支持", "EVIDENCE_SUPPORTED", "SUPPORTED_BY_EVIDENCE" -> LEVEL_SUPPORTED;
            case "待进一步验证", "NEEDS_VERIFICATION", "TO_BE_VERIFIED", "PENDING_VERIFICATION" ->
                    LEVEL_TO_VERIFY;
            default -> null;
        };
    }

    public static boolean isSourceKind(String value) {
        return value != null && SOURCE_KINDS.contains(value.trim().toUpperCase(Locale.ROOT));
    }

    public static boolean isClaimNature(String value) {
        return value != null && CLAIM_NATURES.contains(value);
    }

    public static boolean isMethodNature(String value) {
        return value != null && METHOD_NATURES.contains(value);
    }

    public static boolean isEvidenceNature(String value) {
        return value != null && EVIDENCE_NATURES.contains(value);
    }

    public static Set<String> allKnowledgeTypes() {
        Set<String> types = new LinkedHashSet<>();
        types.add(TYPE_PAPER);
        types.add(TYPE_BOARD);
        for (BoardDefinition board : BOARDS) {
            types.addAll(board.knowledgeTypes());
        }
        return types;
    }
}
