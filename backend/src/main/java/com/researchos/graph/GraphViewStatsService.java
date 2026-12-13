package com.researchos.graph;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 图谱视图统计：所有数字来自数据库，不写死在前端。
 *
 * <p>统计口径与图谱展示保持一致：节点统计项目内未删除的知识条目，
 * 关系统计已确认（APPROVED）的关系；证据数统计未删除的论文提及与原文证据。
 * 统计不受关键词、论文、类型等图谱筛选条件影响，表示该视图的整体数据规模。</p>
 */
@Service
public class GraphViewStatsService {

    /** 技术关系：用于“技术关系数”，聚焦方法演进语义 */
    private static final Set<String> TECHNIQUE_RELATION_TYPES = Set.of(
            "BASED_ON", "IMPROVES", "EXTENDS", "COMBINES", "REPLACES", "COMPARES");

    private final KnowledgeSourceMapper sourceMapper;

    public GraphViewStatsService(KnowledgeSourceMapper sourceMapper) {
        this.sourceMapper = sourceMapper;
    }

    /**
     * @param view      图谱视图
     * @param items     项目内未删除的知识条目
     * @param relations 项目内未删除的知识关系
     */
    public Map<String, Long> stats(GraphViewType view, List<KnowledgeItem> items,
                                   List<KnowledgeRelation> relations) {
        Map<String, Long> result = new LinkedHashMap<>();
        List<KnowledgeRelation> approved = relations.stream()
                .filter(relation -> "APPROVED".equals(relation.getReviewStatus()))
                .toList();
        if (view == GraphViewType.OVERVIEW) {
            Set<Long> itemIds = allIds(items);
            List<KnowledgeRelation> visibleApproved = approved.stream()
                    .filter(relation -> itemIds.contains(relation.getSourceKnowledgeId())
                            && itemIds.contains(relation.getTargetKnowledgeId()))
                    .toList();
            result.put("nodeCount", (long) items.size());
            result.put("edgeCount", (long) visibleApproved.size());
            result.put("paperCount", (long) paperStats(itemIds).papers());
            result.put("pendingNodeCount", items.stream()
                    .filter(item -> "PENDING".equals(item.getReviewStatus())).count());
            result.put("pendingEdgeCount", relations.stream()
                    .filter(relation -> "PENDING".equals(relation.getReviewStatus()))
                    .filter(relation -> itemIds.contains(relation.getSourceKnowledgeId())
                            && itemIds.contains(relation.getTargetKnowledgeId()))
                    .count());
            return result;
        }

        Set<String> viewTypes = GraphViewCatalog.knowledgeTypes(view);
        List<KnowledgeItem> viewItems = items.stream()
                .filter(item -> viewTypes.contains(item.getKnowledgeType()))
                .toList();
        Set<Long> viewIds = allIds(viewItems);
        PaperStats paperStats = paperStats(viewIds);
        // 只统计两端都在当前视图内的已确认关系，与图谱展示保持一致
        List<KnowledgeRelation> viewRelations = approved.stream()
                .filter(relation -> viewIds.contains(relation.getSourceKnowledgeId())
                        && viewIds.contains(relation.getTargetKnowledgeId()))
                .toList();

        switch (view) {
            case LITERATURE -> {
                result.put("paperCount", (long) paperStats.papers());
                result.put("topicCount", countTypes(viewItems, "RESEARCH_TOPIC"));
                result.put("questionCount", countTypes(viewItems, "RESEARCH_PROBLEM", "QUESTION"));
                result.put("paperLinkCount", (long) paperStats.links());
            }
            case EXPERIMENT -> {
                result.put("datasetCount", countTypes(viewItems, "DATASET", "DATA"));
                // 一篇论文对应一条实验流程：只统计有来源论文的实验视图知识
                result.put("flowCount", (long) paperStats.papers());
                result.put("modelCount", countTypes(viewItems, "EXPERIMENT_MODEL"));
                result.put("metricCount", countTypes(viewItems, "METRIC"));
            }
            case METHOD -> {
                result.put("algorithmCount", countTypes(viewItems, "ALGORITHM"));
                result.put("modelCount", countTypes(viewItems, "MODEL"));
                result.put("techniqueRelationCount", countRelations(viewRelations, TECHNIQUE_RELATION_TYPES));
                result.put("paperCount", (long) paperStats.papers());
            }
            case CONCLUSION -> {
                // 结论证据关系允许证据端是方法、数据等其他类型：
                // 至少一端属于结论视图，且两端都必须是当前项目未删除的知识
                Set<Long> allItemIds = allIds(items);
                List<KnowledgeRelation> conclusionRelations = approved.stream()
                        .filter(relation -> GraphViewCatalog.coversRelation(
                                GraphViewType.CONCLUSION, relation.getRelationType()))
                        .filter(relation -> allItemIds.contains(relation.getSourceKnowledgeId())
                                && allItemIds.contains(relation.getTargetKnowledgeId()))
                        .filter(relation -> viewIds.contains(relation.getSourceKnowledgeId())
                                || viewIds.contains(relation.getTargetKnowledgeId()))
                        .toList();
                Set<Long> relationIds = conclusionRelations.stream()
                        .map(KnowledgeRelation::getId)
                        .filter(java.util.Objects::nonNull)
                        .collect(Collectors.toSet());
                result.put("conclusionCount", countTypes(viewItems, "RESEARCH_CONCLUSION", "FINDING"));
                result.put("evidenceCount", evidenceCount(viewIds, relationIds));
                result.put("supportCount", countRelations(conclusionRelations, Set.of("SUPPORTS")));
                result.put("rebuttalCount", countRelations(conclusionRelations, Set.of("REFUTES")));
            }
            default -> {
                // 综合探索已在上面返回，其余视图无额外统计
            }
        }
        return result;
    }

    private Set<Long> allIds(List<KnowledgeItem> items) {
        if (items.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> ids = new HashSet<>();
        for (KnowledgeItem item : items) {
            if (item.getId() != null) {
                ids.add(item.getId());
            }
        }
        return ids;
    }

    private long countTypes(List<KnowledgeItem> items, String... types) {
        Set<String> allowed = Set.of(types);
        return items.stream()
                .filter(item -> allowed.contains(item.getKnowledgeType()))
                .count();
    }

    private long countRelations(List<KnowledgeRelation> relations, Set<String> types) {
        return relations.stream()
                .filter(relation -> types.contains(relation.getRelationType()))
                .count();
    }

    /** 论文数 = 去重来源论文；关联数 = 去重的知识实体-论文组合 */
    private PaperStats paperStats(Set<Long> knowledgeIds) {
        if (knowledgeIds.isEmpty()) {
            return new PaperStats(0, 0);
        }
        List<KnowledgeSource> sources = sourceMapper.selectList(
                new LambdaQueryWrapper<KnowledgeSource>()
                        .in(KnowledgeSource::getKnowledgeId, knowledgeIds)
                        .eq(KnowledgeSource::getDeleted, 0L));
        Set<Long> papers = new HashSet<>();
        Set<String> links = new HashSet<>();
        for (KnowledgeSource source : sources) {
            if (source.getPaperId() == null || source.getKnowledgeId() == null) {
                continue;
            }
            papers.add(source.getPaperId());
            links.add(source.getKnowledgeId() + ":" + source.getPaperId());
        }
        return new PaperStats(papers.size(), links.size());
    }

    /** 证据数 = 结论视图实体关联的证据 + 结论视图关系关联的证据 */
    private long evidenceCount(Set<Long> knowledgeIds, Set<Long> relationIds) {
        if (knowledgeIds.isEmpty() && relationIds.isEmpty()) {
            return 0L;
        }
        LambdaQueryWrapper<KnowledgeSource> query = new LambdaQueryWrapper<KnowledgeSource>()
                .eq(KnowledgeSource::getDeleted, 0L)
                .and(wrapper -> {
                    if (!knowledgeIds.isEmpty()) {
                        wrapper.in(KnowledgeSource::getKnowledgeId, knowledgeIds);
                    }
                    if (!relationIds.isEmpty()) {
                        if (!knowledgeIds.isEmpty()) {
                            wrapper.or();
                        }
                        wrapper.in(KnowledgeSource::getRelationId, relationIds);
                    }
                });
        Long count = sourceMapper.selectCount(query);
        return count == null ? 0L : count;
    }

    private record PaperStats(int papers, int links) {
    }
}
