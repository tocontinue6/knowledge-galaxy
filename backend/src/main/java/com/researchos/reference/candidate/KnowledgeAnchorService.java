package com.researchos.reference.candidate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.crosspaper.CrossPaperTextNormalizer;
import com.researchos.crosspaper.CrossPaperTextNormalizer.Standardized;
import com.researchos.literature.Paper;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.PaperGraphFormalEvidence;
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.PaperGraphSchema;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.reference.search.AcademicSearchProperties;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从核心论文已审核通过的正式知识图谱中提取跨论文检索锚点。
 * 只读取正式图谱节点与原文证据，不使用草稿、旧多图谱或论文标题/摘要作为主检索对象。
 */
@Service
public class KnowledgeAnchorService {

    private static final Pattern LATIN_PHRASE = Pattern.compile("[A-Za-z][A-Za-z0-9\\-\\s/]{2,}");
    private static final int MAX_DESCRIPTION_CHARS = 600;
    private static final int MAX_EVIDENCE_CHARS = 400;
    private static final int MAX_ALIASES = 6;

    /** 优先作为检索锚点的知识类型及优先级（数字越小越优先）。 */
    private static final Map<String, Integer> ANCHOR_TYPES = Map.ofEntries(
            Map.entry(PaperGraphSchema.TYPE_MODEL, 1),
            Map.entry(PaperGraphSchema.TYPE_ALGORITHM, 1),
            Map.entry(PaperGraphSchema.TYPE_METHOD, 1),
            Map.entry(PaperGraphSchema.TYPE_IMPROVEMENT, 1),
            Map.entry(PaperGraphSchema.TYPE_EXISTING_METHOD, 2),
            Map.entry(PaperGraphSchema.TYPE_DATA_PROCESSING, 2),
            Map.entry(PaperGraphSchema.TYPE_THEORY, 2),
            Map.entry(PaperGraphSchema.TYPE_CONCEPT, 2),
            Map.entry(PaperGraphSchema.TYPE_MODEL_MODULE, 3),
            Map.entry(PaperGraphSchema.TYPE_ALGORITHM_STEP, 3),
            Map.entry(PaperGraphSchema.TYPE_MECHANISM, 3),
            Map.entry(PaperGraphSchema.TYPE_DATA_OPERATION, 3));

    private static final Set<String> GENERIC_TITLES = Set.of(
            "方法", "模型", "算法", "技术", "理论", "概念", "框架", "流程", "数据",
            "实验", "分析", "评估", "处理", "研究", "method", "model", "algorithm",
            "framework", "process");

    private final PaperGraphFormalMapper formalMapper;
    private final PaperGraphFormalNodeMapper nodeMapper;
    private final PaperGraphFormalEvidenceMapper evidenceMapper;
    private final AcademicSearchProperties properties;

    public KnowledgeAnchorService(PaperGraphFormalMapper formalMapper,
                                  PaperGraphFormalNodeMapper nodeMapper,
                                  PaperGraphFormalEvidenceMapper evidenceMapper,
                                  AcademicSearchProperties properties) {
        this.formalMapper = formalMapper;
        this.nodeMapper = nodeMapper;
        this.evidenceMapper = evidenceMapper;
        this.properties = properties;
    }

    /** 读取核心论文最新有效正式图谱；没有则返回 null。 */
    public PaperGraphFormal findActiveFormal(Long projectId, Long paperId) {
        if (projectId == null || paperId == null) {
            return null;
        }
        List<PaperGraphFormal> rows = formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getPaperId, paperId)
                .eq(PaperGraphFormal::getStatus, "ACTIVE")
                .eq(PaperGraphFormal::getDeleted, 0L)
                .orderByDesc(PaperGraphFormal::getId)
                .last("LIMIT 1"));
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 提取检索锚点。nodeIds 非空时仅使用指定的正式图谱节点。
     */
    public List<KnowledgeAnchor> extractAnchors(Long projectId, Long paperId, List<Long> nodeIds) {
        PaperGraphFormal formal = findActiveFormal(projectId, paperId);
        if (formal == null) {
            return List.of();
        }
        List<PaperGraphFormalNode> nodes = nodeMapper.selectList(new LambdaQueryWrapper<PaperGraphFormalNode>()
                .eq(PaperGraphFormalNode::getFormalId, formal.getId())
                .eq(PaperGraphFormalNode::getDeleted, 0L)
                .orderByAsc(PaperGraphFormalNode::getSortOrder)
                .orderByAsc(PaperGraphFormalNode::getId));
        if (nodes == null || nodes.isEmpty()) {
            return List.of();
        }
        Map<Long, PaperGraphFormalNode> nodeById = new LinkedHashMap<>();
        for (PaperGraphFormalNode node : nodes) {
            nodeById.put(node.getId(), node);
        }
        Set<Long> selected = nodeIds == null ? Set.of()
                : new LinkedHashSet<>(nodeIds.stream().filter(java.util.Objects::nonNull).toList());
        List<PaperGraphFormalEvidence> evidences = evidenceMapper.selectList(
                new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                        .eq(PaperGraphFormalEvidence::getFormalId, formal.getId())
                        .isNotNull(PaperGraphFormalEvidence::getNodeId)
                        .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                        .orderByAsc(PaperGraphFormalEvidence::getId));
        Map<Long, List<String>> evidenceByNode = new LinkedHashMap<>();
        if (evidences != null) {
            for (PaperGraphFormalEvidence evidence : evidences) {
                String text = trimToNull(evidence.getEvidenceText());
                if (text == null) {
                    continue;
                }
                List<String> list = evidenceByNode.computeIfAbsent(evidence.getNodeId(), key -> new ArrayList<>());
                if (list.size() < 2) {
                    list.add(truncate(text, MAX_EVIDENCE_CHARS));
                }
            }
        }

        List<CandidateAnchor> candidates = new ArrayList<>();
        int order = 0;
        for (PaperGraphFormalNode node : nodes) {
            if (selected.isEmpty() ? false : !selected.contains(node.getId())) {
                continue;
            }
            Integer typePriority = anchorPriority(node.getKnowledgeType());
            if (typePriority == null) {
                continue;
            }
            String title = trimToNull(node.getTitle());
            if (title == null || isGenericTitle(title)) {
                continue;
            }
            Standardized standardized = CrossPaperTextNormalizer.standardizeName(title);
            String canonical = trimToNull(standardized.canonicalName());
            if (canonical == null) {
                continue;
            }
            String englishName = extractEnglishName(title, canonical, standardized.aliases());
            List<String> aliases = new ArrayList<>(standardized.aliases());
            if (englishName != null && !aliases.contains(englishName)) {
                aliases.add(0, englishName);
            }
            String parentTitle = parentTitleOf(node, nodeById);
            List<String> evidenceTexts = evidenceByNode.getOrDefault(node.getId(), List.of());
            String description = truncate(firstNonBlank(node.getSummary(), node.getContent()), MAX_DESCRIPTION_CHARS);
            String type = node.getKnowledgeType() == null ? "" : node.getKnowledgeType().trim().toUpperCase(Locale.ROOT);
            KnowledgeAnchor anchor = new KnowledgeAnchor(node.getId(), title, canonical, englishName,
                    aliases.stream().filter(a -> a != null && !a.isBlank()).distinct().limit(MAX_ALIASES).toList(),
                    type, CrossPaperTextNormalizer.categoryOf(type), description, parentTitle,
                    evidenceTexts, typePriority);
            candidates.add(new CandidateAnchor(anchor, order, node.getSortOrder() == null ? 0 : node.getSortOrder()));
            order++;
        }
        candidates.sort(Comparator.comparingInt((CandidateAnchor item) -> item.anchor().priority())
                .thenComparingInt(CandidateAnchor::sortOrder)
                .thenComparingInt(CandidateAnchor::order));
        int maxAnchors = Math.max(1, Math.min(properties.getKnowledgeMaxAnchors(), 20));
        return candidates.stream().map(CandidateAnchor::anchor).limit(maxAnchors).toList();
    }

    /**
     * 解析核心研究问题：优先取正式图谱中的研究问题/动机节点，其次回退到核心论文标题。
     * 只用于 D 类（相同研究问题其他技术路线）检索与上下文说明。
     */
    public String resolveResearchProblem(Long projectId, Long paperId, Paper paper) {
        PaperGraphFormal formal = findActiveFormal(projectId, paperId);
        if (formal != null) {
            List<PaperGraphFormalNode> nodes = nodeMapper.selectList(new LambdaQueryWrapper<PaperGraphFormalNode>()
                    .eq(PaperGraphFormalNode::getFormalId, formal.getId())
                    .eq(PaperGraphFormalNode::getDeleted, 0L)
                    .in(PaperGraphFormalNode::getKnowledgeType,
                            List.of(PaperGraphSchema.TYPE_PROBLEM, PaperGraphSchema.TYPE_MOTIVATION))
                    .orderByAsc(PaperGraphFormalNode::getSortOrder)
                    .orderByAsc(PaperGraphFormalNode::getId)
                    .last("LIMIT 4"));
            if (nodes != null && !nodes.isEmpty()) {
                StringBuilder builder = new StringBuilder();
                for (PaperGraphFormalNode node : nodes) {
                    String title = trimToNull(node.getTitle());
                    String summary = trimToNull(node.getSummary());
                    if (title == null && summary == null) {
                        continue;
                    }
                    if (builder.length() > 0) {
                        builder.append("；");
                    }
                    builder.append(title == null ? "" : title);
                    if (summary != null) {
                        builder.append(title == null ? "" : "：").append(summary);
                    }
                }
                String problem = trimToNull(builder.toString());
                if (problem != null) {
                    return truncate(problem, 500);
                }
            }
        }
        if (paper == null) {
            return null;
        }
        return truncate(trimToNull(paper.getTitle()), 300);
    }

    private Integer anchorPriority(String knowledgeType) {
        if (knowledgeType == null) {
            return null;
        }
        return ANCHOR_TYPES.get(knowledgeType.trim().toUpperCase(Locale.ROOT));
    }

    private boolean isGenericTitle(String title) {
        String normalized = title.trim().toLowerCase(Locale.ROOT);
        return normalized.length() < 2 || GENERIC_TITLES.contains(normalized);
    }

    private String parentTitleOf(PaperGraphFormalNode node, Map<Long, PaperGraphFormalNode> nodeById) {
        if (node.getParentId() == null) {
            return null;
        }
        PaperGraphFormalNode parent = nodeById.get(node.getParentId());
        if (parent == null) {
            return null;
        }
        String type = parent.getKnowledgeType();
        if (type != null && (PaperGraphSchema.TYPE_PAPER.equalsIgnoreCase(type)
                || PaperGraphSchema.TYPE_BOARD.equalsIgnoreCase(type))) {
            return null;
        }
        String title = trimToNull(parent.getTitle());
        if (title == null || isGenericTitle(title)) {
            return null;
        }
        return title;
    }

    /** 从原标题、规范名或括号别名中提取英文名称；没有可靠英文名称时返回 null，不猜测翻译。 */
    private String extractEnglishName(String title, String canonical, List<String> aliases) {
        List<String> candidates = new ArrayList<>();
        candidates.add(canonical);
        candidates.addAll(aliases);
        candidates.add(title);
        String best = null;
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            Matcher matcher = LATIN_PHRASE.matcher(candidate);
            while (matcher.find()) {
                String phrase = matcher.group().replaceAll("\\s+", " ").trim();
                if (phrase.length() >= 3 && phrase.matches(".*[A-Za-z]{2,}.*")
                        && !GENERIC_TITLES.contains(phrase.toLowerCase(Locale.ROOT))) {
                    if (best == null || phrase.length() > best.length()) {
                        best = phrase;
                    }
                }
            }
        }
        return best;
    }

    private String firstNonBlank(String first, String second) {
        String value = trimToNull(first);
        return value == null ? trimToNull(second) : value;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int maxChars) {
        String text = trimToNull(value);
        if (text == null) {
            return null;
        }
        return text.length() <= maxChars ? text : text.substring(0, maxChars) + "…";
    }

    private record CandidateAnchor(KnowledgeAnchor anchor, int order, int sortOrder) {
    }
}
