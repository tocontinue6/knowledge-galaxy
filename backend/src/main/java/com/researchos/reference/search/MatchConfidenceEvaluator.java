package com.researchos.reference.search;

import com.researchos.common.util.JsonUtils;
import com.researchos.reference.ReferencePaper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 匹配置信度定级（指令 §2.4）：
 * - HIGH：DOI 一致且标题相符；或标题、作者、年份均一致 → 自动确认（MATCHED）；
 * - MEDIUM：标题相似，部分信息缺失或不一致 → 保留候选，用户确认（CANDIDATE）；
 * - LOW：无可靠候选 → 标记失败，不下载（FAILED）。
 *
 * 阶段 3 的检索快照为兼容历史记录仍可重新定级；新检索结果直接写入正式等级。
 */
@Component
public class MatchConfidenceEvaluator {

    public static final String CONFIDENCE_HIGH = "HIGH";
    public static final String CONFIDENCE_MEDIUM = "MEDIUM";
    public static final String CONFIDENCE_LOW = "LOW";

    public static final String STATUS_MATCHED = "MATCHED";
    public static final String STATUS_CANDIDATE = "CANDIDATE";
    public static final String STATUS_FAILED = "FAILED";

    private static final double TITLE_HIGH_THRESHOLD = 0.80;

    public record Assessment(String matchStatus, String matchConfidence, String reason) {
    }

    /**
     * 根据一次已通过校验的检索候选，结合检索前的原始引用元数据定级。
     */
    public Assessment assessCandidate(String matchedBy, CandidateMatcher.Evaluation evaluation,
                                      String originalTitle, List<String> originalAuthors, Integer originalYear,
                                      String candidateTitle, List<String> candidateAuthors, Integer candidateYear) {
        if (evaluation == null || !evaluation.accepted()) {
            return failed("无可靠候选");
        }
        boolean originalTitlePresent = hasText(originalTitle);
        boolean candidateTitlePresent = hasText(candidateTitle);
        boolean titleMatched = originalTitlePresent && candidateTitlePresent
                && evaluation.titleScore() >= TITLE_HIGH_THRESHOLD;
        boolean doiMatched = "DOI".equalsIgnoreCase(matchedBy) || evaluation.doiExact();
        if (doiMatched) {
            if (titleMatched) {
                return new Assessment(STATUS_MATCHED, CONFIDENCE_HIGH, "DOI 一致且标题相符");
            }
            String reason = !originalTitlePresent || !candidateTitlePresent
                    ? "DOI 一致但标题信息缺失，需用户确认"
                    : "DOI 一致但标题不一致，需用户确认";
            return new Assessment(STATUS_CANDIDATE, CONFIDENCE_MEDIUM, reason);
        }

        boolean bothAuthors = originalAuthors != null && !originalAuthors.isEmpty()
                && candidateAuthors != null && !candidateAuthors.isEmpty();
        boolean bothYears = originalYear != null && candidateYear != null;
        boolean authorConsistent = bothAuthors && evaluation.authorScore() > 0;
        boolean yearConsistent = bothYears && originalYear.equals(candidateYear);
        if (titleMatched && authorConsistent && yearConsistent) {
            return new Assessment(STATUS_MATCHED, CONFIDENCE_HIGH, "标题、作者、年份一致");
        }

        String reason;
        if (evaluation.titleScore() < TITLE_HIGH_THRESHOLD) {
            reason = "标题部分相似，需用户确认";
        } else if (!authorConsistent) {
            reason = bothAuthors ? "标题相似但作者不一致，需用户确认" : "标题相似但作者信息缺失，需用户确认";
        } else if (!yearConsistent) {
            reason = bothYears ? "标题、作者相似但年份不一致，需用户确认" : "标题、作者相似但年份缺失，需用户确认";
        } else {
            reason = "标题相似，部分信息缺失或不一致，需用户确认";
        }
        return new Assessment(STATUS_CANDIDATE, CONFIDENCE_MEDIUM, reason);
    }

    /**
     * 重新评估已入库记录。没有检索记录且尚未检索过的 UNMATCHED 记录返回 null（保持未检索状态）。
     */
    public Assessment assessStored(ReferencePaper reference) {
        if (reference == null) {
            return failed("无可靠候选");
        }
        Map<String, Object> snapshot = parseMap(reference.getSearchCandidate());
        if (snapshot != null && !snapshot.isEmpty()) {
            String storedConfidence = upper(text(snapshot.get("matchConfidence")));
            if (CONFIDENCE_HIGH.equals(storedConfidence)) {
                return new Assessment(STATUS_MATCHED, CONFIDENCE_HIGH,
                        textOr(snapshot.get("matchConfidenceReason"), "检索结果已确认"));
            }
            if (CONFIDENCE_MEDIUM.equals(storedConfidence)) {
                return new Assessment(STATUS_CANDIDATE, CONFIDENCE_MEDIUM,
                        textOr(snapshot.get("matchConfidenceReason"), "标题相似，部分信息缺失或不一致，需用户确认"));
            }
            if (CONFIDENCE_LOW.equals(storedConfidence)) {
                return failed(textOr(snapshot.get("matchConfidenceReason"), "无可靠候选"));
            }
            // 兼容阶段 3 尚未写入正式等级的检索快照：按快照中的评分与匹配路径重新定级
            String matchedBy = upper(text(snapshot.get("matchedBy")));
            double titleScore = number(snapshot.get("titleScore"), 0d);
            double authorScore = number(snapshot.get("authorScore"), 0d);
            double yearScore = number(snapshot.get("yearScore"), 0d);
            if ("DOI".equals(matchedBy)) {
                if (titleScore >= TITLE_HIGH_THRESHOLD) {
                    return new Assessment(STATUS_MATCHED, CONFIDENCE_HIGH, "DOI 一致且标题相符");
                }
                return new Assessment(STATUS_CANDIDATE, CONFIDENCE_MEDIUM, "DOI 一致但标题信息缺失或不一致，需用户确认");
            }
            if ("TITLE".equals(matchedBy)) {
                if (titleScore >= TITLE_HIGH_THRESHOLD && authorScore > 0 && yearScore >= 1.0d) {
                    return new Assessment(STATUS_MATCHED, CONFIDENCE_HIGH, "标题、作者、年份一致");
                }
                return new Assessment(STATUS_CANDIDATE, CONFIDENCE_MEDIUM, "标题相似，部分信息缺失或不一致，需用户确认");
            }
        }

        String status = upper(reference.getMatchStatus());
        String confidence = upper(reference.getMatchConfidence());
        if (STATUS_FAILED.equals(status) || CONFIDENCE_LOW.equals(confidence)) {
            return failed("无可靠候选");
        }
        if (STATUS_MATCHED.equals(status) || CONFIDENCE_HIGH.equals(confidence)) {
            return new Assessment(STATUS_MATCHED, CONFIDENCE_HIGH, "已确认匹配");
        }
        if (STATUS_CANDIDATE.equals(status) || CONFIDENCE_MEDIUM.equals(confidence)) {
            return new Assessment(STATUS_CANDIDATE, CONFIDENCE_MEDIUM, "标题相似，部分信息缺失或不一致，需用户确认");
        }
        return null;
    }

    public static Assessment failed(String reason) {
        return new Assessment(STATUS_FAILED, CONFIDENCE_LOW, reason == null ? "无可靠候选" : reason);
    }

    private Map<String, Object> parseMap(String json) {
        if (!hasText(json)) {
            return null;
        }
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            Map<?, ?> parsed = JsonUtils.fromJson(json.substring(start, end + 1), Map.class);
            if (parsed == null || parsed.isEmpty()) {
                return null;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String textOr(Object value, String fallback) {
        String text = text(value);
        return text == null ? fallback : text;
    }

    private String upper(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    private double number(Object value, double fallback) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
