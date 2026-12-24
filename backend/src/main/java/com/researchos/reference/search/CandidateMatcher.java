package com.researchos.reference.search;

import com.researchos.reference.search.AcademicModels.AcademicWork;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 学术检索候选校验器：遵循「有 DOI 用 DOI 核对；无 DOI 用标题、作者、年份、期刊核对」。
 * 阶段 3 仅判断候选是否足以认定为检索匹配（CANDIDATE）；
 * 阶段 4 将在本校验结果基础上按 2.4 计算 HIGH / MEDIUM / LOW 正式置信度。
 */
@Component
public class CandidateMatcher {

    public record Evaluation(
            boolean accepted,
            boolean doiExact,
            double score,
            double titleScore,
            double authorScore,
            double yearScore,
            double journalScore,
            String reason) {
    }

    public record ScoredWork(AcademicWork work, Evaluation evaluation) {
    }

    /**
     * 对候选进行校验。doiExact 为 true 时表示查询本身按 DOI 精确获得。
     */
    public Evaluation evaluate(String refTitle, List<String> refAuthors, Integer refYear, String refJournal,
                               AcademicWork candidate, boolean doiExact) {
        if (candidate == null) {
            return new Evaluation(false, doiExact, 0, 0, 0, 0, 0, "空候选");
        }
        if (doiExact) {
            double titleScore = titleMetrics(refTitle, candidate.getTitle()).dice();
            return new Evaluation(true, true, 1.0, round(titleScore), round(authorScore(refAuthors, candidate.getAuthors())),
                    round(yearScore(refYear, candidate.getYear())), round(journalScore(refJournal, candidate.getJournal())),
                    "DOI 精确匹配");
        }

        TitleMetrics metrics = titleMetrics(refTitle, candidate.getTitle());
        boolean titleOk = metrics.dice() >= 0.80
                || (metrics.containment() >= 0.80 && metrics.dice() >= 0.50)
                || metrics.refContainedInCandidate();
        boolean hasRefAuthors = refAuthors != null && !refAuthors.isEmpty();
        boolean hasCandAuthors = candidate.getAuthors() != null && !candidate.getAuthors().isEmpty();
        double authorScore = authorScore(refAuthors, candidate.getAuthors());
        boolean authorOk = true;
        if (hasRefAuthors && hasCandAuthors) {
            authorOk = authorScore > 0;
        } else if (hasRefAuthors) {
            // 双方作者信息不全时，要求标题高度一致才允许通过作者核对
            authorOk = metrics.dice() >= 0.90;
        }
        boolean yearOk = yearCompatible(refYear, candidate.getYear());
        double yearScore = yearScore(refYear, candidate.getYear());
        double journalScore = journalScore(refJournal, candidate.getJournal());
        boolean journalStrong = journalScore >= 0.8;

        boolean accepted = titleOk && authorOk && yearOk;
        if (!accepted && titleOk && !hasRefAuthors && !hasCandAuthors && yearOk) {
            accepted = false; // 无作者信息且标题不足以单独确认时不接受
        }

        double score = 0.50 * metrics.dice() + 0.15 * metrics.containment()
                + 0.15 * authorScore + 0.10 * yearScore + 0.10 * journalScore;
        String reason;
        if (accepted) {
            reason = "标题、作者、年份核对通过" + (journalStrong ? "（期刊/会议一致）" : "");
        } else if (!titleOk) {
            reason = "标题相似度不足";
        } else if (!authorOk) {
            reason = "作者不一致";
        } else if (!yearOk) {
            reason = "年份差异过大";
        } else {
            reason = "核对未通过";
        }
        return new Evaluation(accepted, false, round(score), round(metrics.dice()),
                round(authorScore), round(yearScore), round(journalScore), reason);
    }

    /**
     * 从候选列表中选出校验通过且得分最高的一条。
     */
    public Optional<ScoredWork> selectBest(String refTitle, List<String> refAuthors, Integer refYear,
                                           String refJournal, List<AcademicWork> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        ScoredWork best = null;
        for (AcademicWork candidate : candidates) {
            Evaluation evaluation = evaluate(refTitle, refAuthors, refYear, refJournal, candidate, false);
            if (!evaluation.accepted()) {
                continue;
            }
            if (best == null || evaluation.score() > best.evaluation().score()) {
                best = new ScoredWork(candidate, evaluation);
            }
        }
        return Optional.ofNullable(best);
    }

    public enum ResolutionOutcome {
        MATCHED,
        NOT_FOUND,
        AMBIGUOUS
    }

    public record Resolution(ResolutionOutcome outcome, ScoredWork best, List<ScoredWork> accepted) {
    }

    /**
     * 在不放宽原有校验规则的前提下区分「唯一匹配」「无可靠匹配」「匹配歧义」。
     * 多个已通过校验且得分非常接近的不同作品无法可靠确认时返回 AMBIGUOUS，不强行挑选。
     */
    public Resolution resolveBest(String refTitle, List<String> refAuthors, Integer refYear,
                                  String refJournal, List<AcademicWork> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return new Resolution(ResolutionOutcome.NOT_FOUND, null, List.of());
        }
        List<ScoredWork> accepted = new ArrayList<>();
        for (AcademicWork candidate : candidates) {
            Evaluation evaluation = evaluate(refTitle, refAuthors, refYear, refJournal, candidate, false);
            if (!evaluation.accepted()) {
                continue;
            }
            boolean duplicated = accepted.stream().anyMatch(item -> sameWork(item.work(), candidate));
            if (!duplicated) {
                accepted.add(new ScoredWork(candidate, evaluation));
            }
        }
        if (accepted.isEmpty()) {
            return new Resolution(ResolutionOutcome.NOT_FOUND, null, List.of());
        }
        accepted.sort((left, right) -> Double.compare(right.evaluation().score(), left.evaluation().score()));
        ScoredWork best = accepted.get(0);
        if (accepted.size() > 1) {
            ScoredWork second = accepted.get(1);
            if (Math.abs(best.evaluation().score() - second.evaluation().score()) <= 0.01) {
                return new Resolution(ResolutionOutcome.AMBIGUOUS, best, List.copyOf(accepted));
            }
        }
        return new Resolution(ResolutionOutcome.MATCHED, best, List.copyOf(accepted));
    }

    private boolean sameWork(AcademicWork left, AcademicWork right) {
        if (left == null || right == null) {
            return false;
        }
        String leftDoi = normalizeDoi(left.getDoi());
        String rightDoi = normalizeDoi(right.getDoi());
        if (leftDoi != null && rightDoi != null && leftDoi.equalsIgnoreCase(rightDoi)) {
            return true;
        }
        String leftId = left.getExternalId() == null ? null : left.getExternalId().trim();
        String rightId = right.getExternalId() == null ? null : right.getExternalId().trim();
        return leftId != null && !leftId.isEmpty() && leftId.equals(rightId);
    }

    // ------------------------------------------------------------------ 评分工具

    public static String normalizeDoi(String doi) {
        if (doi == null) {
            return null;
        }
        String value = doi.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://doi.org/")) {
            value = value.substring("https://doi.org/".length());
        } else if (lower.startsWith("http://doi.org/")) {
            value = value.substring("http://doi.org/".length());
        } else if (lower.startsWith("doi:")) {
            value = value.substring(4);
        }
        value = value.trim();
        return value.isEmpty() ? null : value;
    }

    static double authorScore(List<String> refAuthors, List<String> candAuthors) {
        Set<String> refSurnames = surnames(refAuthors);
        Set<String> candSurnames = surnames(candAuthors);
        if (refSurnames.isEmpty() || candSurnames.isEmpty()) {
            return 0.0;
        }
        int overlap = 0;
        for (String surname : refSurnames) {
            if (candSurnames.contains(surname)) {
                overlap++;
            }
        }
        if (overlap == 0) {
            // 兼容全名包含（如中文姓名或含中间名）
            for (String ref : refSurnames) {
                for (String cand : candSurnames) {
                    if (ref.length() >= 2 && cand.length() >= 2 && (ref.contains(cand) || cand.contains(ref))) {
                        overlap++;
                        break;
                    }
                }
            }
        }
        if (overlap == 0) {
            return 0.0;
        }
        return Math.min(1.0, overlap / (double) Math.min(refSurnames.size(), candSurnames.size()));
    }

    private static Set<String> surnames(List<String> authors) {
        if (authors == null || authors.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<>();
        for (String author : authors) {
            if (author == null || author.isBlank()) {
                continue;
            }
            String normalized = normalizeText(author);
            if (normalized.isEmpty()) {
                continue;
            }
            String[] tokens = normalized.split(" ");
            if (tokens.length == 0) {
                continue;
            }
            String surname = tokens[tokens.length - 1];
            if (surname.length() >= 2) {
                result.add(surname);
            }
        }
        return result;
    }

    static boolean yearCompatible(Integer refYear, Integer candYear) {
        if (refYear == null || candYear == null) {
            return true;
        }
        return Math.abs(refYear - candYear) <= 2;
    }

    static double yearScore(Integer refYear, Integer candYear) {
        if (refYear == null || candYear == null) {
            return 0.5;
        }
        int diff = Math.abs(refYear - candYear);
        if (diff == 0) {
            return 1.0;
        }
        if (diff == 1) {
            return 0.8;
        }
        if (diff == 2) {
            return 0.5;
        }
        return 0.0;
    }

    static double journalScore(String refJournal, String candJournal) {
        if (refJournal == null || refJournal.isBlank() || candJournal == null || candJournal.isBlank()) {
            return 0.5;
        }
        String a = normalizeText(refJournal);
        String b = normalizeText(candJournal);
        if (a.isEmpty() || b.isEmpty()) {
            return 0.5;
        }
        if (a.equals(b) || a.contains(b) || b.contains(a)) {
            return 1.0;
        }
        Set<String> tokensA = new HashSet<>(Arrays.asList(a.split(" ")));
        Set<String> tokensB = new HashSet<>(Arrays.asList(b.split(" ")));
        tokensA.removeAll(Collections.singleton(""));
        tokensB.removeAll(Collections.singleton(""));
        if (tokensA.isEmpty() || tokensB.isEmpty()) {
            return 0.3;
        }
        Set<String> common = new HashSet<>(tokensA);
        common.retainAll(tokensB);
        double overlap = common.size() / (double) Math.min(tokensA.size(), tokensB.size());
        return overlap >= 0.6 ? 0.9 : overlap > 0 ? 0.5 : 0.2;
    }

    record TitleMetrics(double dice, double containment, boolean refContainedInCandidate) {
    }

    static TitleMetrics titleMetrics(String refTitle, String candTitle) {
        String a = normalizeText(refTitle);
        String b = normalizeText(candTitle);
        if (a.isEmpty() || b.isEmpty()) {
            return new TitleMetrics(0, 0, false);
        }
        if (a.equals(b)) {
            return new TitleMetrics(1.0, 1.0, true);
        }
        List<String> tokensA = tokenize(a);
        List<String> tokensB = tokenize(b);
        if (tokensA.isEmpty() || tokensB.isEmpty()) {
            return new TitleMetrics(0, 0, false);
        }
        Set<String> setA = new HashSet<>(tokensA);
        Set<String> setB = new HashSet<>(tokensB);
        Set<String> common = new HashSet<>(setA);
        common.retainAll(setB);
        double dice = 2.0 * common.size() / (setA.size() + setB.size());
        double containment = common.size() / (double) setA.size();
        boolean contained = a.length() >= 12 && b.contains(a);
        return new TitleMetrics(dice, containment, contained);
    }

    private static List<String> tokenize(String normalized) {
        String[] parts = normalized.split(" ");
        List<String> tokens = new ArrayList<>();
        for (String part : parts) {
            if (!part.isBlank()) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    private static String normalizeText(String value) {
        if (value == null) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        return normalized.replaceAll("[^a-z0-9\\u4e00-\\u9fff]+", " ").trim();
    }

    private static double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }
}
