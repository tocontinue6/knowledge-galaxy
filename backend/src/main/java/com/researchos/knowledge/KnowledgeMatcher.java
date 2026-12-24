package com.researchos.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 知识条目相关度匹配：把自然语言问句切成可匹配的词元，再按标题/别名/内容命中打分。
 *
 * <p>项目内已审核知识数量有限，直接在应用层过滤打分，避免为知识表新增全文索引。
 * 只用整串 LIKE 会因问句包含疑问词而几乎无法命中，这里改用词元命中与加权相关度。</p>
 */
@Component
public class KnowledgeMatcher {

    private static final int MAX_CANDIDATES = 300;
    private static final int MAX_TOKENS = 12;
    private static final int CONTENT_PREVIEW_CHARS = 500;
    private static final double TITLE_WEIGHT = 3.0;
    private static final double CONTENT_WEIGHT = 1.0;

    private static final Pattern LATIN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9+#._-]{1,}");
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fa5]+");
    private static final Set<String> STOPWORDS = Set.of(
            "这个", "那个", "这些", "那些", "项目", "论文", "文献", "哪些", "什么", "如何",
            "怎么", "是否", "可以", "需要", "一个", "里的", "中的", "以及", "我们", "他们",
            "目前", "现在", "请问", "帮我", "一下", "关于", "其中", "主要", "具体", "相关",
            "是什", "有什", "么是", "为什", "有哪", "些改");

    private final KnowledgeItemMapper itemMapper;

    public KnowledgeMatcher(KnowledgeItemMapper itemMapper) {
        this.itemMapper = itemMapper;
    }

    /**
     * 按相关度返回当前项目的已审核知识，无匹配时返回空列表。
     */
    public List<Match> match(Long projectId, String query, int limit) {
        if (projectId == null || limit <= 0) {
            return List.of();
        }
        List<String> tokens = tokenize(query);
        if (tokens.isEmpty()) {
            return List.of();
        }
        List<Match> matches = new ArrayList<>();
        for (KnowledgeItem item : loadCandidates(projectId)) {
            double score = score(item, tokens);
            if (score > 0) {
                matches.add(new Match(item, score));
            }
        }
        matches.sort(KnowledgeMatcher::compare);
        return matches.size() <= limit ? matches : matches.subList(0, limit);
    }

    /**
     * 按相关度返回一组项目内的已审核知识，用于全局对话跨项目检索；
     * projectIds 为空列表表示无可用项目，返回空；projectIds 为 null 表示不限项目（管理员）。
     */
    public List<Match> matchByProjects(List<Long> projectIds, String query, int limit) {
        if (limit <= 0 || (projectIds != null && projectIds.isEmpty())) {
            return List.of();
        }
        List<String> tokens = tokenize(query);
        if (tokens.isEmpty()) {
            return List.of();
        }
        List<Match> matches = new ArrayList<>();
        for (KnowledgeItem item : loadCandidatesByProjects(projectIds)) {
            double score = score(item, tokens);
            if (score > 0) {
                matches.add(new Match(item, score));
            }
        }
        matches.sort(KnowledgeMatcher::compare);
        return matches.size() <= limit ? matches : matches.subList(0, limit);
    }

    /** 词元：英文/数字词 + 中文二元组，去停用词并保序去重 */
    public static List<String> tokenize(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String text = query.trim();
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        Matcher latin = LATIN.matcher(text);
        while (latin.find()) {
            addToken(tokens, latin.group());
        }
        Matcher cjk = CJK.matcher(text);
        while (cjk.find()) {
            String segment = cjk.group();
            if (segment.length() <= 2) {
                addToken(tokens, segment);
                continue;
            }
            for (int index = 0; index + 2 <= segment.length(); index++) {
                addToken(tokens, segment.substring(index, index + 2));
            }
        }
        return tokens.stream().limit(MAX_TOKENS).toList();
    }

    private static void addToken(LinkedHashSet<String> tokens, String token) {
        String normalized = token.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() < 2 || STOPWORDS.contains(normalized)) {
            return;
        }
        tokens.add(normalized);
    }

    private List<KnowledgeItem> loadCandidates(Long projectId) {
        QueryWrapper<KnowledgeItem> wrapper = new QueryWrapper<>();
        wrapper.select("id", "project_id", "title", "alias", "knowledge_type", "confidence",
                        "LEFT(content, " + CONTENT_PREVIEW_CHARS + ") AS content")
                .eq("project_id", projectId)
                .eq("review_status", "APPROVED")
                .eq("deleted", 0L)
                .orderByDesc("confidence", "id")
                .last("LIMIT " + MAX_CANDIDATES);
        return itemMapper.selectList(wrapper);
    }

    private List<KnowledgeItem> loadCandidatesByProjects(List<Long> projectIds) {
        QueryWrapper<KnowledgeItem> wrapper = new QueryWrapper<>();
        wrapper.select("id", "project_id", "title", "alias", "knowledge_type", "confidence",
                        "LEFT(content, " + CONTENT_PREVIEW_CHARS + ") AS content")
                .eq("review_status", "APPROVED")
                .eq("deleted", 0L)
                .in(projectIds != null, "project_id", projectIds)
                .orderByDesc("confidence", "id")
                .last("LIMIT " + MAX_CANDIDATES);
        return itemMapper.selectList(wrapper);
    }

    private static double score(KnowledgeItem item, List<String> tokens) {
        String title = (safe(item.getTitle()) + " " + safe(item.getAlias())).toLowerCase(Locale.ROOT);
        String content = safe(item.getContent()).toLowerCase(Locale.ROOT);
        double hit = 0;
        for (String token : tokens) {
            if (title.contains(token)) {
                hit += TITLE_WEIGHT;
            } else if (content.contains(token)) {
                hit += CONTENT_WEIGHT;
            }
        }
        return hit / (TITLE_WEIGHT * tokens.size());
    }

    private static int compare(Match left, Match right) {
        int byScore = Double.compare(right.score(), left.score());
        if (byScore != 0) {
            return byScore;
        }
        int byConfidence = confidence(right.item()).compareTo(confidence(left.item()));
        if (byConfidence != 0) {
            return byConfidence;
        }
        return Long.compare(right.item().getId(), left.item().getId());
    }

    private static BigDecimal confidence(KnowledgeItem item) {
        return item.getConfidence() == null ? BigDecimal.ZERO : item.getConfidence();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    /** 匹配结果：知识条目 + 归一化相关度（0~1） */
    public record Match(KnowledgeItem item, double score) {
    }
}
