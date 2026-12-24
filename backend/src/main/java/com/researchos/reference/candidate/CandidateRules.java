package com.researchos.reference.candidate;

import com.researchos.reference.search.CandidateMatcher;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.Locale;

/**
 * 候选推荐的程序初筛规则（第 1 步）：
 * 1. 年份优先级：近 3 年优先、近 5 年正常、5 年以上降级但保留（不因年份早或摘要缺失直接删除）；
 * 2. 去重键：优先 DOI，其次标准化标题 + 年份；用于向后追踪候选与项目内论文复用判断。
 */
public final class CandidateRules {

    public static final String YEAR_RECENT_3Y = "RECENT_3Y";
    public static final String YEAR_RECENT_5Y = "RECENT_5Y";
    public static final String YEAR_OLDER = "OLDER";
    public static final String YEAR_UNKNOWN = "UNKNOWN";

    public static final String SOURCE_REFERENCE = "REFERENCE";
    public static final String SOURCE_CITING = "CITING";
    public static final String SOURCE_MANUAL = "MANUAL";
    /** 基于核心论文正式知识图谱节点多路检索得到的候选 */
    public static final String SOURCE_KNOWLEDGE = "KNOWLEDGE";

    public static final String INCLUDED_NO = "NOT_INCLUDED";
    public static final String INCLUDED_YES = "INCLUDED";

    private CandidateRules() {
    }

    public static String yearPriority(Integer year) {
        if (year == null || year <= 0) {
            return YEAR_UNKNOWN;
        }
        int diff = LocalDate.now().getYear() - year;
        if (diff <= 3) {
            return YEAR_RECENT_3Y;
        }
        if (diff <= 5) {
            return YEAR_RECENT_5Y;
        }
        return YEAR_OLDER;
    }

    public static String normalizeDoi(String doi) {
        String normalized = CandidateMatcher.normalizeDoi(doi);
        return normalized == null ? null : normalized.toLowerCase(Locale.ROOT);
    }

    public static String normalizeTitle(String title) {
        if (title == null) {
            return null;
        }
        String text = Normalizer.normalize(title, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();
        return text.isEmpty() ? null : text;
    }

    /** 候选去重键：DOI 优先，其次标准化标题 + 年份。 */
    public static String dedupeKey(String doi, String title, Integer year) {
        String normDoi = normalizeDoi(doi);
        if (normDoi != null) {
            return "doi:" + normDoi;
        }
        String normTitle = normalizeTitle(title);
        if (normTitle != null) {
            return "title:" + normTitle + ":" + (year == null ? "" : year);
        }
        return null;
    }
}
