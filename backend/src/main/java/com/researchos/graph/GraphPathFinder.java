package com.researchos.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 关系路径搜索：只遍历已审核关系，限制最大深度、路径数量和搜索规模。
 * 起点终点相同或不存在时由调用方处理；本类只负责纯图搜索。
 */
public final class GraphPathFinder {

    public static final int DEFAULT_MAX_DEPTH = 4;
    public static final int MIN_MAX_DEPTH = 2;
    public static final int MAX_MAX_DEPTH = 5;
    public static final int DEFAULT_MAX_PATHS = 5;
    public static final int MAX_PATHS_LIMIT = 10;

    /** 单次搜索最多展开的边数，防止稠密图产生无边界查询 */
    private static final int MAX_EXPANSIONS = 20000;

    public record Path(List<Long> nodeIds, List<KnowledgeRelation> edges) {
    }

    public record Result(List<Path> paths, boolean truncated) {
    }

    private GraphPathFinder() {
    }

    public static Result find(Long sourceId, Long targetId, List<KnowledgeRelation> relations,
                              int maxDepth, int maxPaths) {
        Map<Long, List<KnowledgeRelation>> adjacency = new HashMap<>();
        for (KnowledgeRelation relation : relations) {
            if (relation == null || relation.getSourceKnowledgeId() == null
                    || relation.getTargetKnowledgeId() == null) {
                continue;
            }
            if (!"APPROVED".equals(relation.getReviewStatus())) {
                continue;
            }
            adjacency.computeIfAbsent(relation.getSourceKnowledgeId(), key -> new ArrayList<>())
                    .add(relation);
            if (!relation.getSourceKnowledgeId().equals(relation.getTargetKnowledgeId())) {
                adjacency.computeIfAbsent(relation.getTargetKnowledgeId(), key -> new ArrayList<>())
                        .add(relation);
            }
        }
        adjacency.values().forEach(list ->
                list.sort(Comparator.comparing(KnowledgeRelation::getId)));

        Deque<Path> queue = new ArrayDeque<>();
        queue.add(new Path(List.of(sourceId), List.of()));
        List<Path> paths = new ArrayList<>();
        boolean truncated = false;
        int expansions = 0;

        search:
        while (!queue.isEmpty()) {
            Path current = queue.poll();
            int depth = current.edges().size();
            Long last = current.nodeIds().get(current.nodeIds().size() - 1);
            List<KnowledgeRelation> nextRelations = adjacency.getOrDefault(last, List.of());
            if (depth >= maxDepth) {
                for (KnowledgeRelation relation : nextRelations) {
                    Long next = otherEndpoint(relation, last);
                    if (!current.nodeIds().contains(next)) {
                        truncated = true;
                        break;
                    }
                }
                continue;
            }
            for (KnowledgeRelation relation : nextRelations) {
                Long next = otherEndpoint(relation, last);
                if (current.nodeIds().contains(next)) {
                    continue;
                }
                expansions++;
                if (expansions > MAX_EXPANSIONS) {
                    truncated = true;
                    break search;
                }
                List<Long> nodeIds = new ArrayList<>(current.nodeIds());
                nodeIds.add(next);
                List<KnowledgeRelation> edges = new ArrayList<>(current.edges());
                edges.add(relation);
                Path nextPath = new Path(nodeIds, edges);
                if (next.equals(targetId)) {
                    paths.add(nextPath);
                    if (paths.size() >= maxPaths) {
                        truncated = true;
                        break search;
                    }
                } else {
                    queue.add(nextPath);
                }
            }
        }
        return new Result(paths, truncated);
    }

    private static Long otherEndpoint(KnowledgeRelation relation, Long current) {
        return relation.getSourceKnowledgeId().equals(current)
                ? relation.getTargetKnowledgeId()
                : relation.getSourceKnowledgeId();
    }
}
