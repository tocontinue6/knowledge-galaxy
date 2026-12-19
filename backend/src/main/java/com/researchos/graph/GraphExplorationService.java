package com.researchos.graph;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.CrossPaperGroupResponse;
import com.researchos.graph.dto.CrossPaperItemResponse;
import com.researchos.graph.dto.CrossPaperMatchResponse;
import com.researchos.graph.dto.GraphPathEdgeResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphPathNodeResponse;
import com.researchos.graph.dto.GraphPathResponse;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 跨图谱探索：关系路径搜索与跨论文查询。
 *
 * <p>路径只遍历已审核关系，并按深度、路径数量与搜索规模截断；
 * 跨论文结果只依据图谱中的明确关系与来源证据，不把语义相似度当作论文关系。
 * 所有查询都先校验项目权限，并只使用当前项目未删除的知识、关系与文献。</p>
 */
@Service
public class GraphExplorationService {

    static final String CROSS_PAPER_SCOPE_NOTE =
            "仅展示图谱中已审核的明确关系与来源证据；语义相似检索未启用，不会把相似度结果当作论文关系。";

    private static final Set<String> METHOD_TYPES = Set.of(
            "METHOD", "ALGORITHM", "MODEL", "NETWORK_STRUCTURE", "TECH_MODULE",
            "OPTIMIZATION_STRATEGY", "LOSS_FUNCTION", "TRAINING_METHOD", "FEATURE_EXTRACTION");

    private static final Set<String> QUESTION_TYPES = Set.of(
            "RESEARCH_PROBLEM", "QUESTION", "RESEARCH_TOPIC", "RESEARCH_FIELD",
            "HYPOTHESIS", "BACKGROUND", "RESEARCH_GOAL");

    private static final Set<String> DATASET_TYPES = Set.of(
            "DATASET", "DATA", "DATA_SOURCE", "DATA_COLLECTION", "DATA_PROCESSING", "DATA_SPLIT");

    private static final Set<String> CONTRAST_RELATIONS = Set.of("REFUTES", "CONTRASTS", "LIMITS");

    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final KnowledgeSourceMapper sourceMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final ProjectAccessGuard accessGuard;

    public GraphExplorationService(KnowledgeItemMapper itemMapper,
                                   KnowledgeRelationMapper relationMapper,
                                   KnowledgeSourceMapper sourceMapper,
                                   ProjectPaperMapper projectPaperMapper,
                                   PaperMapper paperMapper,
                                   ProjectAccessGuard accessGuard) {
        this.itemMapper = itemMapper;
        this.relationMapper = relationMapper;
        this.sourceMapper = sourceMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.accessGuard = accessGuard;
    }

    /**
     * 起点到终点的可验证关系路径；同一对实体可能存在多条路径。
     */
    public GraphPathExploreResponse paths(Long projectId, Long sourceId, Long targetId,
                                          Integer maxDepth, Integer maxPaths,
                                          Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        if (sourceId == null || targetId == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择起点和终点实体");
        }
        if (sourceId.equals(targetId)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "起点和终点不能是同一实体");
        }
        requireKnowledgeInProject(sourceId, projectId);
        requireKnowledgeInProject(targetId, projectId);

        int depth = clamp(maxDepth == null ? GraphPathFinder.DEFAULT_MAX_DEPTH : maxDepth,
                GraphPathFinder.MIN_MAX_DEPTH, GraphPathFinder.MAX_MAX_DEPTH);
        int pathLimit = clamp(maxPaths == null ? GraphPathFinder.DEFAULT_MAX_PATHS : maxPaths,
                1, GraphPathFinder.MAX_PATHS_LIMIT);

        Map<Long, KnowledgeItem> itemMap = itemsById(projectId);
        List<KnowledgeRelation> relations = approvedRelations(projectId, itemMap.keySet());
        GraphPathFinder.Result result = GraphPathFinder.find(
                sourceId, targetId, relations, depth, pathLimit);
        Map<Long, Paper> papers = projectPapers(projectId);
        return assemblePaths(sourceId, targetId, depth, result, itemMap, papers);
    }

    /** 按给定路径搜索结果组装响应；Neo4j 实现复用同一组装口径 */
    public GraphPathExploreResponse assemblePaths(Long sourceId, Long targetId, int depth,
                                                  GraphPathFinder.Result result,
                                                  Map<Long, KnowledgeItem> itemMap,
                                                  Map<Long, Paper> papers) {
        Set<Long> nodeIds = new LinkedHashSet<>();
        nodeIds.add(sourceId);
        nodeIds.add(targetId);
        result.paths().forEach(path -> nodeIds.addAll(path.nodeIds()));
        List<GraphPathNodeResponse> nodes = nodeIds.stream()
                .map(itemMap::get)
                .filter(Objects::nonNull)
                .map(item -> new GraphPathNodeResponse(item.getId(), item.getTitle(),
                        item.getKnowledgeType(), item.getReviewStatus()))
                .toList();

        List<GraphPathResponse> paths = result.paths().stream()
                .map(path -> new GraphPathResponse(path.nodeIds(), path.edges().size(),
                        path.edges().stream()
                                .map(relation -> toPathEdge(relation, itemMap, papers))
                                .toList()))
                .toList();

        return new GraphPathExploreResponse(sourceId, targetId, depth, result.truncated(),
                nodes, paths);
    }

    /**
     * 围绕一个知识实体查询相关论文：按明确关系分组，不生成语义相似结果。
     */
    public CrossPaperExploreResponse crossPaper(Long projectId, Long knowledgeId,
                                                Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        KnowledgeItem focal = requireKnowledgeInProject(knowledgeId, projectId);

        Map<Long, KnowledgeItem> itemMap = itemsById(projectId);
        List<KnowledgeRelation> relations = approvedRelations(projectId, itemMap.keySet());
        return buildCrossPaper(projectId, focal, itemMap, relations);
    }

    /** 按给定的直接关系集合组装跨论文分组；Neo4j 实现复用同一分组与证据口径 */
    public CrossPaperExploreResponse buildCrossPaper(Long projectId, KnowledgeItem focal,
                                                     Map<Long, KnowledgeItem> itemMap,
                                                     List<KnowledgeRelation> relations) {
        List<KnowledgeRelation> direct = relations.stream()
                .filter(relation -> focal.getId().equals(relation.getSourceKnowledgeId())
                        || focal.getId().equals(relation.getTargetKnowledgeId()))
                .toList();

        Map<Long, List<KnowledgeRelation>> directByNeighbor = new LinkedHashMap<>();
        for (KnowledgeRelation relation : direct) {
            Long neighborId = otherEndpoint(relation, focal.getId());
            directByNeighbor.computeIfAbsent(neighborId, key -> new ArrayList<>()).add(relation);
        }

        Set<Long> sourceIds = new HashSet<>(directByNeighbor.keySet());
        sourceIds.add(focal.getId());
        Map<Long, List<KnowledgeSource>> sources = sourcesByKnowledge(sourceIds);
        Map<Long, Paper> papers = projectPapers(projectId);

        Set<Long> methodIds = neighborIdsOfType(itemMap, directByNeighbor.keySet(), METHOD_TYPES);
        if (METHOD_TYPES.contains(focal.getKnowledgeType())) {
            methodIds.add(focal.getId());
        }
        Set<Long> questionIds = neighborIdsOfType(itemMap, directByNeighbor.keySet(), QUESTION_TYPES);
        if (QUESTION_TYPES.contains(focal.getKnowledgeType())) {
            questionIds.add(focal.getId());
        }
        Set<Long> datasetIds = neighborIdsOfType(itemMap, directByNeighbor.keySet(), DATASET_TYPES);
        if (DATASET_TYPES.contains(focal.getKnowledgeType())) {
            datasetIds.add(focal.getId());
        }
        Set<Long> contrastIds = direct.stream()
                .filter(relation -> CONTRAST_RELATIONS.contains(relation.getRelationType()))
                .map(relation -> otherEndpoint(relation, focal.getId()))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        List<CrossPaperGroupResponse> groups = List.of(
                group("MENTION", "提到同一实体",
                        "与当前实体直接关联的来源论文与原文提及。",
                        matchesOf(focal, null, focal.getId(), sources, papers), papers),
                group("RELATED_METHOD", "使用相关方法",
                        "通过已审核关系连接的方法类实体所在论文。",
                        matchesOfNodes(methodIds, itemMap, directByNeighbor, focal, sources, papers),
                        papers),
                group("SIMILAR_QUESTION", "研究相似问题",
                        "通过已审核关系连接的研究问题、主题或假设所在论文。",
                        matchesOfNodes(questionIds, itemMap, directByNeighbor, focal, sources, papers),
                        papers),
                group("CONTRAST", "报告不同结论",
                        "通过反驳、冲突或限制关系连接的结论、发现与证据。",
                        matchesOfNodes(contrastIds, itemMap, directByNeighbor, focal, sources, papers),
                        papers),
                group("SHARED_DATASET", "使用相同数据集",
                        "通过已审核关系连接的数据集类实体所在论文。",
                        matchesOfNodes(datasetIds, itemMap, directByNeighbor, focal, sources, papers),
                        papers));

        return new CrossPaperExploreResponse(focal.getId(), focal.getTitle(),
                focal.getKnowledgeType(), CROSS_PAPER_SCOPE_NOTE, groups);
    }

    private List<CrossPaperMatchResponse> matchesOfNodes(Set<Long> knowledgeIds,
                                                         Map<Long, KnowledgeItem> itemMap,
                                                         Map<Long, List<KnowledgeRelation>> directByNeighbor,
                                                         KnowledgeItem focal,
                                                         Map<Long, List<KnowledgeSource>> sources,
                                                         Map<Long, Paper> papers) {
        List<CrossPaperMatchResponse> matches = new ArrayList<>();
        for (Long id : knowledgeIds) {
            KnowledgeItem item = itemMap.get(id);
            if (item == null) {
                continue;
            }
            if (id.equals(focal.getId())) {
                matches.addAll(matchesOf(focal, null, focal.getId(), sources, papers));
                continue;
            }
            for (KnowledgeRelation relation : directByNeighbor.getOrDefault(id, List.of())) {
                matches.addAll(matchesOf(item, relation, focal.getId(), sources, papers));
            }
        }
        return matches;
    }

    /**
     * 一个实体在一篇论文中的匹配：关系主证据与实体来源证据都保留，
     * 没有来源论文的记录不会出现在跨论文结果中。
     */
    private List<CrossPaperMatchResponse> matchesOf(KnowledgeItem knowledge,
                                                    KnowledgeRelation relation,
                                                    Long focalId,
                                                    Map<Long, List<KnowledgeSource>> sources,
                                                    Map<Long, Paper> papers) {
        List<CrossPaperMatchResponse> matches = new ArrayList<>();
        String direction = relation == null ? "SELF"
                : focalId.equals(relation.getSourceKnowledgeId()) ? "OUT" : "IN";
        if (relation != null && relation.getPaperId() != null
                && papers.containsKey(relation.getPaperId())) {
            matches.add(new CrossPaperMatchResponse(relation.getPaperId(), knowledge.getId(),
                    knowledge.getTitle(), knowledge.getKnowledgeType(), relation.getId(),
                    relation.getRelationType(), direction, relation.getJudgmentType(),
                    relation.getReviewStatus(), relation.getEvidenceText(),
                    relation.getEvidencePage(), relation.getEvidenceChunkId()));
        }
        for (KnowledgeSource source : sources.getOrDefault(knowledge.getId(), List.of())) {
            if (source.getPaperId() == null || !papers.containsKey(source.getPaperId())) {
                continue;
            }
            if ("REJECTED".equals(source.getReviewStatus())) {
                continue;
            }
            matches.add(new CrossPaperMatchResponse(source.getPaperId(), knowledge.getId(),
                    knowledge.getTitle(), knowledge.getKnowledgeType(),
                    relation == null ? null : relation.getId(),
                    relation == null ? null : relation.getRelationType(), direction,
                    source.getEvidenceType(), source.getReviewStatus(),
                    source.getEvidenceText(), source.getPageNumber(), source.getChunkId()));
        }
        return matches;
    }

    private CrossPaperGroupResponse group(String key, String label, String description,
                                          List<CrossPaperMatchResponse> matches,
                                          Map<Long, Paper> papers) {
        Map<Long, List<CrossPaperMatchResponse>> byPaper = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (CrossPaperMatchResponse match : matches) {
            if (match.paperId() == null || !papers.containsKey(match.paperId())) {
                continue;
            }
            String dedupKey = match.paperId() + "|" + match.knowledgeId() + "|"
                    + match.relationId() + "|" + match.evidencePage() + "|"
                    + (match.evidenceText() == null ? "" : match.evidenceText());
            if (!seen.add(dedupKey)) {
                continue;
            }
            byPaper.computeIfAbsent(match.paperId(), id -> new ArrayList<>()).add(match);
        }
        List<CrossPaperItemResponse> items = byPaper.entrySet().stream()
                .map(entry -> {
                    Paper paper = papers.get(entry.getKey());
                    return new CrossPaperItemResponse(paper.getId(), paper.getTitle(),
                            paper.getPublicationYear(), entry.getValue());
                })
                .sorted(Comparator
                        .comparing(CrossPaperItemResponse::publicationYear,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(CrossPaperItemResponse::title,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        return new CrossPaperGroupResponse(key, label, description, items);
    }

    private Set<Long> neighborIdsOfType(Map<Long, KnowledgeItem> itemMap,
                                        Set<Long> neighborIds, Set<String> types) {
        Set<Long> result = new LinkedHashSet<>();
        for (Long id : neighborIds) {
            KnowledgeItem item = itemMap.get(id);
            if (item != null && types.contains(item.getKnowledgeType())) {
                result.add(id);
            }
        }
        return result;
    }

    private GraphPathEdgeResponse toPathEdge(KnowledgeRelation relation,
                                             Map<Long, KnowledgeItem> itemMap,
                                             Map<Long, Paper> papers) {
        KnowledgeItem source = itemMap.get(relation.getSourceKnowledgeId());
        KnowledgeItem target = itemMap.get(relation.getTargetKnowledgeId());
        Paper paper = relation.getPaperId() == null ? null : papers.get(relation.getPaperId());
        return new GraphPathEdgeResponse(relation.getId(), relation.getSourceKnowledgeId(),
                relation.getTargetKnowledgeId(),
                source == null ? "" : source.getTitle(),
                target == null ? "" : target.getTitle(),
                relation.getRelationType(), relation.getLabel(), relation.getDescription(),
                relation.getSourceType(), relation.getReviewStatus(), relation.getJudgmentType(),
                relation.getConfidence(), relation.getPaperId(),
                paper == null ? null : paper.getTitle(), relation.getEvidenceText(),
                relation.getEvidencePage(), relation.getEvidenceChunkId());
    }

    public Map<Long, KnowledgeItem> itemsById(Long projectId) {
        List<KnowledgeItem> items = itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .orderByAsc(KnowledgeItem::getId));
        Map<Long, KnowledgeItem> map = new LinkedHashMap<>();
        items.forEach(item -> map.put(item.getId(), item));
        return map;
    }

    private List<KnowledgeRelation> approvedRelations(Long projectId, Set<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return List.of();
        }
        return relationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .eq(KnowledgeRelation::getReviewStatus, "APPROVED")
                        .orderByAsc(KnowledgeRelation::getId))
                .stream()
                .filter(relation -> "APPROVED".equals(relation.getReviewStatus()))
                .filter(relation -> itemIds.contains(relation.getSourceKnowledgeId())
                        && itemIds.contains(relation.getTargetKnowledgeId()))
                .toList();
    }

    private Map<Long, List<KnowledgeSource>> sourcesByKnowledge(Set<Long> knowledgeIds) {
        if (knowledgeIds.isEmpty()) {
            return Map.of();
        }
        return sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .in(KnowledgeSource::getKnowledgeId, knowledgeIds)
                        .eq(KnowledgeSource::getDeleted, 0L)
                        .orderByAsc(KnowledgeSource::getId))
                .stream()
                .collect(Collectors.groupingBy(KnowledgeSource::getKnowledgeId,
                        LinkedHashMap::new, Collectors.toList()));
    }

    /** 只返回当前项目仍关联、未删除的文献，防止跨项目泄露标题 */
    public Map<Long, Paper> projectPapers(Long projectId) {
        List<ProjectPaper> links = projectPaperMapper.selectList(
                new LambdaQueryWrapper<ProjectPaper>()
                        .eq(ProjectPaper::getProjectId, projectId)
                        .eq(ProjectPaper::getDeleted, 0L));
        Set<Long> paperIds = links.stream()
                .map(ProjectPaper::getPaperId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (paperIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Paper> papers = new LinkedHashMap<>();
        for (Paper paper : paperMapper.selectBatchIds(paperIds)) {
            if (paper != null && (paper.getDeleted() == null || paper.getDeleted() == 0L)) {
                papers.put(paper.getId(), paper);
            }
        }
        return papers;
    }

    public KnowledgeItem requireKnowledgeInProject(Long knowledgeId, Long projectId) {
        KnowledgeItem item = itemMapper.selectById(knowledgeId);
        if (item == null || (item.getDeleted() != null && item.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识条目不存在或已删除");
        }
        if (!item.getProjectId().equals(projectId)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "知识条目不属于当前项目");
        }
        return item;
    }

    private Long otherEndpoint(KnowledgeRelation relation, Long focalId) {
        return relation.getSourceKnowledgeId().equals(focalId)
                ? relation.getTargetKnowledgeId()
                : relation.getSourceKnowledgeId();
    }

    private int clamp(int value, int min, int max) {
        return Math.min(Math.max(value, min), max);
    }
}
