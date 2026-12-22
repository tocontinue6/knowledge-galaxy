package com.researchos.crosspaper;

import com.researchos.papergraph.PaperGraphSchema;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 跨论文知识标准化与规则校验工具（阶段二）：
 * 名称标准化、别名/缩写提取、版本/变体识别与类型兼容判断。
 * 只做确定性文本处理，不做语义猜测；语义判定交给 AI 语境判断与规则校验。
 */
public final class CrossPaperTextNormalizer {

    public static final String CATEGORY_METHOD = "METHOD";
    public static final String CATEGORY_THEORY = "THEORY";

    /** 本阶段支持自动匹配的知识类型：研究方法（模型/算法/技术）与理论/核心概念 */
    private static final Set<String> SUPPORTED_TYPES = Set.of(
            PaperGraphSchema.TYPE_METHOD,
            PaperGraphSchema.TYPE_EXISTING_METHOD,
            PaperGraphSchema.TYPE_MODEL,
            PaperGraphSchema.TYPE_ALGORITHM,
            PaperGraphSchema.TYPE_DATA_PROCESSING,
            PaperGraphSchema.TYPE_IMPROVEMENT,
            PaperGraphSchema.TYPE_THEORY,
            PaperGraphSchema.TYPE_CONCEPT);

    private static final Set<String> THEORY_TYPES = Set.of(
            PaperGraphSchema.TYPE_THEORY,
            PaperGraphSchema.TYPE_CONCEPT);

    private static final Pattern PARENTHESES = Pattern.compile("[（(]([^（()）]{2,40})[）)]");
    private static final Pattern VERSION_SUFFIX = Pattern.compile(
            "(?:[-_\\s]+|^)(v?\\d+(?:\\.\\d+)*[a-z]?|xl|large|base|small|tiny|mini|lite|plus|pro|improved|\\+\\+|\\+)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CHINESE_VERSION_SUFFIX = Pattern.compile(
            "(?:改进版?|增强版?|轻量版?|版本?\\s*\\d+(?:\\.\\d+)*)$");
    /** 无分隔符的尾随版本：YOLOv5 / GPT4 / ResNet50 等 */
    private static final Pattern TRAILING_VERSION = Pattern.compile(
            "(?i)(?:v(\\d+(?:\\.\\d+)*)|([a-z\\u4e00-\\u9fa5])(\\d+(?:\\.\\d+)*))$");

    private CrossPaperTextNormalizer() {
    }

    public static boolean isSupportedType(String knowledgeType) {
        return knowledgeType != null
                && SUPPORTED_TYPES.contains(knowledgeType.trim().toUpperCase(Locale.ROOT));
    }

    public static Set<String> supportedTypes() {
        return SUPPORTED_TYPES;
    }

    public static String categoryOf(String knowledgeType) {
        if (knowledgeType == null) {
            return CATEGORY_METHOD;
        }
        String upper = knowledgeType.trim().toUpperCase(Locale.ROOT);
        return THEORY_TYPES.contains(upper) ? CATEGORY_THEORY : CATEGORY_METHOD;
    }

    /** 规范化检索键：全半角统一、小写、去除标点与空白，保留字母数字与中文 */
    public static String normalizeKey(String raw) {
        if (raw == null) {
            return "";
        }
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        text = text.toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isLetterOrDigit(ch) || Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN) {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    /** 展示用规范标题：去首尾空白、合并空格、全角括号转半角 */
    public static String cleanTitle(String raw) {
        if (raw == null) {
            return "";
        }
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim();
        return text.replaceAll("\\s+", " ");
    }

    /**
     * 提取规范名与别名：
     * 1. 标题中括号内的缩写/别名单独存为别名；
     * 2. 原始标题本身也作为别名保留（若与规范名不同）。
     */
    public static Standardized standardizeName(String title) {
        String cleaned = cleanTitle(title);
        String canonical = cleaned;
        Set<String> aliases = new LinkedHashSet<>();
        if (!cleaned.isEmpty()) {
            Matcher matcher = PARENTHESES.matcher(cleaned);
            List<String> inside = new ArrayList<>();
            while (matcher.find()) {
                String value = matcher.group(1).trim();
                if (!value.isEmpty()) {
                    inside.add(value);
                }
            }
            if (!inside.isEmpty()) {
                String without = PARENTHESES.matcher(cleaned).replaceAll("").replaceAll("\\s+", " ").trim();
                if (!without.isEmpty()) {
                    canonical = without;
                    for (String value : inside) {
                        aliases.add(value);
                        aliases.addAll(expandAbbreviation(value));
                    }
                }
            }
            if (!canonical.equalsIgnoreCase(cleaned)) {
                aliases.add(cleaned);
            }
            // 英文缩写本身作为节点标题时，别名包含口语化复数/连字符变体
            String compact = canonical.replaceAll("\\s+", "");
            if (!compact.isEmpty() && !compact.equals(canonical)) {
                aliases.add(compact);
            }
        }
        final String canonicalFinal = canonical;
        final String canonicalKey = normalizeKey(canonicalFinal);
        aliases.removeIf(alias -> alias == null || alias.isBlank()
                || normalizeKey(alias).isEmpty()
                || normalizeKey(alias).equals(canonicalKey));
        return new Standardized(canonicalFinal, canonicalKey, new ArrayList<>(aliases));
    }

    private static List<String> expandAbbreviation(String value) {
        List<String> result = new ArrayList<>();
        // 括号内若同时含中英文别名，用逗号/分号分隔，分别保留
        for (String part : value.split("[,，;；/、]")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && normalizeKey(trimmed).length() >= 2) {
                result.add(trimmed);
            }
        }
        return result;
    }

    /** 版本/变体解析：返回基础名称键与版本标识；无法识别时 variant 为空 */
    public static VariantInfo parseVariant(String title) {
        String cleaned = cleanTitle(title);
        String canonical = standardizeName(cleaned).canonicalName();
        String base = canonical;
        String variant = null;
        Matcher matcher = VERSION_SUFFIX.matcher(canonical);
        if (matcher.find()) {
            variant = matcher.group(1).trim().toLowerCase(Locale.ROOT);
            base = canonical.substring(0, matcher.start()).trim();
        } else {
            Matcher chinese = CHINESE_VERSION_SUFFIX.matcher(canonical);
            if (chinese.find()) {
                variant = chinese.group().trim();
                base = canonical.substring(0, chinese.start()).trim();
            } else {
                Matcher trailing = TRAILING_VERSION.matcher(canonical);
                if (trailing.find()) {
                    if (trailing.group(1) != null) {
                        variant = "v" + trailing.group(1);
                        base = canonical.substring(0, trailing.start()).trim();
                    } else if (trailing.group(3) != null) {
                        variant = trailing.group(3);
                        // 保留版本前的最后一个字母作为基础名的一部分
                        base = (canonical.substring(0, trailing.start()) + trailing.group(2)).trim();
                    }
                }
            }
        }
        if (base.isEmpty()) {
            base = canonical;
            variant = null;
        }
        return new VariantInfo(base, normalizeKey(base), variant);
    }

    /** 字符二元组 Dice 相似度，用于候选召回辅助（仅召回，不单独作为匹配依据） */
    public static double similarity(String left, String right) {
        String a = normalizeKey(left);
        String b = normalizeKey(right);
        if (a.isEmpty() || b.isEmpty()) {
            return 0d;
        }
        if (a.equals(b)) {
            return 1d;
        }
        if (a.length() < 2 || b.length() < 2) {
            return 0d;
        }
        Set<String> bigramsA = new LinkedHashSet<>();
        for (int i = 0; i < a.length() - 1; i++) {
            bigramsA.add(a.substring(i, i + 2));
        }
        Set<String> bigramsB = new LinkedHashSet<>();
        for (int i = 0; i < b.length() - 1; i++) {
            bigramsB.add(b.substring(i, i + 2));
        }
        int overlap = 0;
        for (String gram : bigramsA) {
            if (bigramsB.contains(gram)) {
                overlap++;
            }
        }
        return (2d * overlap) / (bigramsA.size() + bigramsB.size());
    }

    /** 名称集合是否与给定键集合中任一相等 */
    public static boolean matchesAnyKey(String candidateText, Set<String> keys) {
        if (candidateText == null || keys == null || keys.isEmpty()) {
            return false;
        }
        Standardized standardized = standardizeName(candidateText);
        if (keys.contains(standardized.key())) {
            return true;
        }
        for (String alias : standardized.aliases()) {
            if (keys.contains(normalizeKey(alias))) {
                return true;
            }
        }
        return false;
    }

    public static String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.length() <= max) {
            return trimmed;
        }
        return trimmed.substring(0, Math.max(max - 1, 1)) + "…";
    }

    public record Standardized(String canonicalName, String key, List<String> aliases) {
    }

    public record VariantInfo(String baseName, String baseKey, String variant) {
        public boolean hasVariant() {
            return variant != null && !variant.isBlank();
        }
    }
}
