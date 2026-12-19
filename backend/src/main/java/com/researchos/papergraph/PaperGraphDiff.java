package com.researchos.papergraph;

import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelationTypes;
import com.researchos.papergraph.dto.PaperGraphDiffResponse;
import com.researchos.papergraph.dto.PaperGraphDiffResponse.DiffItem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/**
 * 新草稿与当前正式图谱的差异计算：按知识节点语义匹配（中心论文 / 板块 / 板块+标题），
 * 关系按类型与两端节点匹配，证据随所属节点或关系比较。
 *
 * <p>只做读取与差异输出，不修改正式图谱，保证 AI 重新分析结果仅以新草稿/差异呈现给用户处理。</p>
 */
final class PaperGraphDiff {

    private PaperGraphDiff() {
    }

    record SnapshotNode(Long id, Long parentId, String board, String knowledgeType, String title,
                        String summary, String content, String claimNature, String methodNature,
                        String attributesJson, boolean needsConfirmation, int sortOrder) {
    }

    record SnapshotRelation(Long id, Long sourceNodeId, Long targetNodeId, String relationKind,
                            String relationType, String label, String description,
                            String evidenceNature, boolean needsConfirmation) {
    }

    record SnapshotEvidence(Long id, Long nodeId, Long relationId, String evidenceNature,
                            String sourceKind, Integer pageNumber, String section,
                            String evidenceText, String reasoning, String evidenceLevel,
                            boolean needsConfirmation) {
    }

    record Snapshot(List<SnapshotNode> nodes, List<SnapshotRelation> relations,
                    List<SnapshotEvidence> evidence) {

        static Snapshot empty() {
            return new Snapshot(List.of(), List.of(), List.of());
        }

        Map<Long, SnapshotNode> nodeById() {
            Map<Long, SnapshotNode> map = new LinkedHashMap<>();
            for (SnapshotNode node : nodes) {
                if (node.id() != null) {
                    map.put(node.id(), node);
                }
            }
            return map;
        }

        Map<Long, SnapshotRelation> relationById() {
            Map<Long, SnapshotRelation> map = new LinkedHashMap<>();
            for (SnapshotRelation relation : relations) {
                if (relation.id() != null) {
                    map.put(relation.id(), relation);
                }
            }
            return map;
        }

        List<SnapshotEvidence> evidenceOfNode(Long nodeId) {
            return evidence.stream().filter(item -> Objects.equals(item.nodeId(), nodeId)).toList();
        }

        List<SnapshotEvidence> evidenceOfRelation(Long relationId) {
            return evidence.stream().filter(item -> Objects.equals(item.relationId(), relationId)).toList();
        }
    }

    static Snapshot ofDraft(List<PaperGraphNode> nodes, List<PaperGraphRelation> relations,
                            List<PaperGraphEvidence> evidence) {
        List<SnapshotNode> nodeList = new ArrayList<>();
        for (PaperGraphNode node : nodes) {
            nodeList.add(new SnapshotNode(node.getId(), node.getParentId(), node.getBoard(),
                    node.getKnowledgeType(), node.getTitle(), node.getSummary(), node.getContent(),
                    node.getClaimNature(), node.getMethodNature(), node.getAttributesJson(),
                    isTrue(node.getNeedsConfirmation()),
                    node.getSortOrder() == null ? 0 : node.getSortOrder()));
        }
        List<SnapshotRelation> relationList = new ArrayList<>();
        for (PaperGraphRelation relation : relations) {
            relationList.add(new SnapshotRelation(relation.getId(), relation.getSourceNodeId(),
                    relation.getTargetNodeId(), relation.getRelationKind(), relation.getRelationType(),
                    relation.getLabel(), relation.getDescription(), relation.getEvidenceNature(),
                    isTrue(relation.getNeedsConfirmation())));
        }
        List<SnapshotEvidence> evidenceList = new ArrayList<>();
        for (PaperGraphEvidence item : evidence) {
            evidenceList.add(new SnapshotEvidence(item.getId(), item.getNodeId(), item.getRelationId(),
                    item.getEvidenceNature(), item.getSourceKind(), item.getPageNumber(),
                    item.getSection(), item.getEvidenceText(), item.getReasoning(),
                    item.getEvidenceLevel(), isTrue(item.getNeedsConfirmation())));
        }
        return new Snapshot(nodeList, relationList, evidenceList);
    }

    static Snapshot ofFormal(List<PaperGraphFormalNode> nodes, List<PaperGraphFormalRelation> relations,
                             List<PaperGraphFormalEvidence> evidence) {
        List<SnapshotNode> nodeList = new ArrayList<>();
        for (PaperGraphFormalNode node : nodes) {
            nodeList.add(new SnapshotNode(node.getId(), node.getParentId(), node.getBoard(),
                    node.getKnowledgeType(), node.getTitle(), node.getSummary(), node.getContent(),
                    node.getClaimNature(), node.getMethodNature(), node.getAttributesJson(),
                    isTrue(node.getNeedsConfirmation()),
                    node.getSortOrder() == null ? 0 : node.getSortOrder()));
        }
        List<SnapshotRelation> relationList = new ArrayList<>();
        for (PaperGraphFormalRelation relation : relations) {
            relationList.add(new SnapshotRelation(relation.getId(), relation.getSourceNodeId(),
                    relation.getTargetNodeId(), relation.getRelationKind(), relation.getRelationType(),
                    relation.getLabel(), relation.getDescription(), relation.getEvidenceNature(),
                    isTrue(relation.getNeedsConfirmation())));
        }
        List<SnapshotEvidence> evidenceList = new ArrayList<>();
        for (PaperGraphFormalEvidence item : evidence) {
            evidenceList.add(new SnapshotEvidence(item.getId(), item.getNodeId(), item.getRelationId(),
                    item.getEvidenceNature(), item.getSourceKind(), item.getPageNumber(),
                    item.getSection(), item.getEvidenceText(), item.getReasoning(),
                    item.getEvidenceLevel(), isTrue(item.getNeedsConfirmation())));
        }
        return new Snapshot(nodeList, relationList, evidenceList);
    }

    static PaperGraphDiffResponse diff(Snapshot formal, Snapshot draft, boolean hasFormal,
                                       Long draftId, Long formalId) {
        Map<String, SnapshotNode> formalNodes = keyNodes(formal.nodes());
        Map<String, SnapshotNode> draftNodes = keyNodes(draft.nodes());
        Map<Long, String> draftKeyById = nodeKeyById(draftNodes);
        Map<Long, String> formalKeyById = nodeKeyById(formalNodes);

        List<DiffItem> addedNodes = new ArrayList<>();
        List<DiffItem> removedNodes = new ArrayList<>();
        List<DiffItem> changedNodes = new ArrayList<>();
        for (Map.Entry<String, SnapshotNode> entry : draftNodes.entrySet()) {
            SnapshotNode draftNode = entry.getValue();
            SnapshotNode formalNode = formalNodes.get(entry.getKey());
            if (formalNode == null) {
                addedNodes.add(new DiffItem(entry.getKey(), draftNode.title(),
                        describeAddedNode(draftNode), List.of()));
                continue;
            }
            List<String> changes = nodeChanges(formalNode, draftNode, formalKeyById, draftKeyById,
                    formal, draft);
            if (!changes.isEmpty()) {
                changedNodes.add(new DiffItem(entry.getKey(), draftNode.title(),
                        "修改：" + String.join("、", changes), changes));
            }
        }
        for (Map.Entry<String, SnapshotNode> entry : formalNodes.entrySet()) {
            if (!draftNodes.containsKey(entry.getKey())) {
                removedNodes.add(new DiffItem(entry.getKey(), entry.getValue().title(),
                        "正式图谱中存在、新草稿未包含", List.of()));
            }
        }

        Map<String, SnapshotRelation> formalRelations = keyRelations(formal, formalKeyById);
        Map<String, SnapshotRelation> draftRelations = keyRelations(draft, draftKeyById);
        List<DiffItem> addedRelations = new ArrayList<>();
        List<DiffItem> removedRelations = new ArrayList<>();
        List<DiffItem> changedRelations = new ArrayList<>();
        Map<Long, String> formalTitles = nodeTitleById(formal);
        Map<Long, String> draftTitles = nodeTitleById(draft);
        for (Map.Entry<String, SnapshotRelation> entry : draftRelations.entrySet()) {
            SnapshotRelation draftRelation = entry.getValue();
            SnapshotRelation formalRelation = formalRelations.get(entry.getKey());
            String title = describeRelation(draftRelation, draftTitles);
            if (formalRelation == null) {
                addedRelations.add(new DiffItem(entry.getKey(), title,
                        "新增语义关联：" + safe(draftRelation.description()), List.of()));
                continue;
            }
            List<String> changes = relationChanges(formalRelation, draftRelation, formal, draft);
            if (!changes.isEmpty()) {
                changedRelations.add(new DiffItem(entry.getKey(), title,
                        "修改：" + String.join("、", changes), changes));
            }
        }
        for (Map.Entry<String, SnapshotRelation> entry : formalRelations.entrySet()) {
            if (!draftRelations.containsKey(entry.getKey())) {
                SnapshotRelation relation = entry.getValue();
                removedRelations.add(new DiffItem(entry.getKey(),
                        describeRelation(relation, formalTitles),
                        "正式图谱中存在、新草稿未包含", List.of()));
            }
        }

        boolean identical = addedNodes.isEmpty() && removedNodes.isEmpty() && changedNodes.isEmpty()
                && addedRelations.isEmpty() && removedRelations.isEmpty() && changedRelations.isEmpty();
        return new PaperGraphDiffResponse(draftId, formalId, hasFormal, identical,
                addedNodes.size(), removedNodes.size(), changedNodes.size(),
                addedRelations.size(), removedRelations.size(), changedRelations.size(),
                addedNodes, removedNodes, changedNodes, addedRelations, removedRelations, changedRelations);
    }

    private static List<String> nodeChanges(SnapshotNode previous, SnapshotNode current,
                                            Map<Long, String> previousParentKeys,
                                            Map<Long, String> currentParentKeys,
                                            Snapshot previousSnapshot, Snapshot currentSnapshot) {
        List<String> changes = new ArrayList<>();
        if (!sameText(previous.title(), current.title())) {
            changes.add("标题");
        }
        if (!sameText(previous.summary(), current.summary())) {
            changes.add("摘要");
        }
        if (!sameText(previous.content(), current.content())) {
            changes.add("内容");
        }
        if (!Objects.equals(previous.board(), current.board())) {
            changes.add("板块");
        }
        if (!Objects.equals(previous.knowledgeType(), current.knowledgeType())) {
            changes.add("知识类型");
        }
        if (!Objects.equals(previous.claimNature(), current.claimNature())) {
            changes.add("陈述性质");
        }
        if (!Objects.equals(previous.methodNature(), current.methodNature())) {
            changes.add("方法性质");
        }
        if (!sameAttributes(previous.attributesJson(), current.attributesJson())) {
            changes.add("属性/实验数据");
        }
        String previousParent = previous.parentId() == null ? null : previousParentKeys.get(previous.parentId());
        String currentParent = current.parentId() == null ? null : currentParentKeys.get(current.parentId());
        if (!Objects.equals(previousParent, currentParent)) {
            changes.add("上级节点/层级");
        }
        if (previous.needsConfirmation() != current.needsConfirmation()) {
            changes.add("待确认标记");
        }
        if (!evidenceSignature(previousSnapshot.evidenceOfNode(previous.id()))
                .equals(evidenceSignature(currentSnapshot.evidenceOfNode(current.id())))) {
            changes.add("证据");
        }
        return changes;
    }

    private static List<String> relationChanges(SnapshotRelation previous, SnapshotRelation current,
                                                Snapshot previousSnapshot, Snapshot currentSnapshot) {
        List<String> changes = new ArrayList<>();
        if (!sameText(previous.description(), current.description())) {
            changes.add("关系说明");
        }
        if (!Objects.equals(previous.evidenceNature(), current.evidenceNature())) {
            changes.add("证据性质");
        }
        if (previous.needsConfirmation() != current.needsConfirmation()) {
            changes.add("待确认标记");
        }
        if (!evidenceSignature(previousSnapshot.evidenceOfRelation(previous.id()))
                .equals(evidenceSignature(currentSnapshot.evidenceOfRelation(current.id())))) {
            changes.add("证据");
        }
        return changes;
    }

    private static List<String> evidenceSignature(List<SnapshotEvidence> evidence) {
        TreeSet<String> signature = new TreeSet<>();
        for (SnapshotEvidence item : evidence) {
            signature.add(String.join("|",
                    safe(item.evidenceNature()), safe(item.sourceKind()),
                    item.pageNumber() == null ? "" : String.valueOf(item.pageNumber()),
                    safe(item.section()), safe(item.evidenceText()), safe(item.reasoning()),
                    safe(item.evidenceLevel())));
        }
        return new ArrayList<>(signature);
    }

    private static Map<String, SnapshotNode> keyNodes(List<SnapshotNode> nodes) {
        List<SnapshotNode> sorted = new ArrayList<>(nodes);
        sorted.sort(Comparator.comparingInt(SnapshotNode::sortOrder)
                .thenComparing(node -> node.id() == null ? Long.MAX_VALUE : node.id()));
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, SnapshotNode> result = new LinkedHashMap<>();
        for (SnapshotNode node : sorted) {
            String base = baseNodeKey(node);
            int count = counts.merge(base, 1, Integer::sum);
            String key = count == 1 ? base : base + "#" + count;
            result.put(key, node);
        }
        return result;
    }

    private static String baseNodeKey(SnapshotNode node) {
        if (PaperGraphSchema.TYPE_PAPER.equals(node.knowledgeType())) {
            return "paper";
        }
        if (PaperGraphSchema.TYPE_BOARD.equals(node.knowledgeType())) {
            return "board:" + safe(node.board()).toUpperCase(Locale.ROOT);
        }
        return "node:" + safe(node.board()).toUpperCase(Locale.ROOT) + ":"
                + normalizeTitle(node.title());
    }

    private static Map<Long, String> nodeKeyById(Map<String, SnapshotNode> keyedNodes) {
        Map<Long, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, SnapshotNode> entry : keyedNodes.entrySet()) {
            if (entry.getValue().id() != null) {
                result.put(entry.getValue().id(), entry.getKey());
            }
        }
        return result;
    }

    private static Map<String, SnapshotRelation> keyRelations(Snapshot snapshot,
                                                              Map<Long, String> nodeKeyById) {
        List<SnapshotRelation> sorted = new ArrayList<>(snapshot.relations());
        sorted.sort(Comparator.comparing(relation -> relation.id() == null ? Long.MAX_VALUE : relation.id()));
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, SnapshotRelation> result = new LinkedHashMap<>();
        for (SnapshotRelation relation : sorted) {
            if (!KnowledgeRelationTypes.Category.SEMANTIC.name().equals(relation.relationKind())
                    && !KnowledgeRelationTypes.isControlledSemantic(relation.relationType())) {
                // 层级归属通过节点 parent 变化体现，不重复进入语义关系差异
                continue;
            }
            String source = nodeKeyById.getOrDefault(relation.sourceNodeId(),
                    "?" + relation.sourceNodeId());
            String target = nodeKeyById.getOrDefault(relation.targetNodeId(),
                    "?" + relation.targetNodeId());
            if (KnowledgeRelationTypes.COMPARES.equals(relation.relationType())
                    && source.compareTo(target) > 0) {
                String swap = source;
                source = target;
                target = swap;
            }
            String base = safe(relation.relationType()) + "|" + source + "->" + target;
            int count = counts.merge(base, 1, Integer::sum);
            result.put(count == 1 ? base : base + "#" + count, relation);
        }
        return result;
    }

    private static Map<Long, String> nodeTitleById(Snapshot snapshot) {
        Map<Long, String> result = new LinkedHashMap<>();
        for (SnapshotNode node : snapshot.nodes()) {
            if (node.id() != null) {
                result.put(node.id(), node.title());
            }
        }
        return result;
    }

    private static String describeAddedNode(SnapshotNode node) {
        if (node.board() == null || node.board().isBlank()) {
            return "新增节点（" + safe(node.knowledgeType()) + "）";
        }
        return "新增节点（" + safe(node.board()) + " / " + safe(node.knowledgeType()) + "）";
    }

    private static String describeRelation(SnapshotRelation relation, Map<Long, String> titles) {
        String label = relation.label() != null && !relation.label().isBlank()
                ? relation.label()
                : safe(relation.relationType());
        String source = titles.getOrDefault(relation.sourceNodeId(), "节点#" + relation.sourceNodeId());
        String target = titles.getOrDefault(relation.targetNodeId(), "节点#" + relation.targetNodeId());
        return source + " —[" + label + "]→ " + target;
    }

    private static boolean sameText(String left, String right) {
        return safe(left).trim().equals(safe(right).trim());
    }

    private static boolean sameAttributes(String left, String right) {
        if (left == null && right == null) {
            return true;
        }
        Object leftValue = JsonUtils.fromJson(left, Object.class);
        Object rightValue = JsonUtils.fromJson(right, Object.class);
        if (leftValue == null || rightValue == null) {
            return safe(left).equals(safe(right));
        }
        return Objects.equals(leftValue, rightValue);
    }

    private static String normalizeTitle(String title) {
        if (title == null) {
            return "";
        }
        return title.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static boolean isTrue(Integer value) {
        return value != null && value != 0;
    }
}
