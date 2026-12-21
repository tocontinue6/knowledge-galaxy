package com.researchos.papergraph;

import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelationTypes;
import com.researchos.papergraph.PaperGraphDiff.Snapshot;
import com.researchos.papergraph.PaperGraphDiff.SnapshotEvidence;
import com.researchos.papergraph.PaperGraphDiff.SnapshotNode;
import com.researchos.papergraph.PaperGraphDiff.SnapshotRelation;
import com.researchos.papergraph.dto.PaperGraphValidationResponse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 整图审核与编辑校验（《单篇研究论文知识图谱设计规范 V1.0》§5、§6、§10）：
 * 固定结构（中心论文 + 四个一级板块 + 受控知识类型）、层级合法性、受控语义关系及证据、
 * 作者明确陈述与 AI 分析区分。errors 阻止审核通过，warnings 仅提示人工确认。
 */
final class PaperGraphReviewValidator {

    record Result(boolean valid, List<String> errors, List<String> warnings,
                  int pendingConfirmationCount) {
        PaperGraphValidationResponse toResponse() {
            return new PaperGraphValidationResponse(valid, errors, warnings, pendingConfirmationCount);
        }
    }

    private PaperGraphReviewValidator() {
    }

    static Result validate(Snapshot snapshot) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Map<Long, SnapshotNode> nodeById = snapshot.nodeById();
        Map<Long, SnapshotRelation> relationById = snapshot.relationById();
        int pending = 0;
        for (SnapshotNode node : snapshot.nodes()) {
            pending += node.needsConfirmation() ? 1 : 0;
        }
        for (SnapshotRelation relation : snapshot.relations()) {
            pending += relation.needsConfirmation() ? 1 : 0;
        }
        for (SnapshotEvidence evidence : snapshot.evidence()) {
            pending += evidence.needsConfirmation() ? 1 : 0;
        }
        if (pending > 0) {
            warnings.add("仍有 " + pending + " 项标记为待核对，审核通过后将视为已确认并清除标注");
        }

        validateNodes(snapshot, nodeById, errors);
        validateRelations(snapshot, nodeById, relationById, errors);
        validateEvidence(snapshot, nodeById, relationById, errors);
        validateLimitations(snapshot, nodeById, errors);

        return new Result(errors.isEmpty(), List.copyOf(errors), List.copyOf(warnings), pending);
    }

    private static void validateNodes(Snapshot snapshot, Map<Long, SnapshotNode> nodeById,
                                      List<String> errors) {
        List<SnapshotNode> roots = snapshot.nodes().stream()
                .filter(node -> PaperGraphSchema.TYPE_PAPER.equals(node.knowledgeType())).toList();
        if (roots.size() != 1) {
            errors.add("图谱必须有且仅有一个中心论文节点");
        }
        SnapshotNode root = roots.isEmpty() ? null : roots.get(0);
        if (root != null && root.parentId() != null) {
            errors.add("中心论文节点不能有上级节点");
        }

        Map<String, SnapshotNode> boards = new LinkedHashMap<>();
        for (SnapshotNode node : snapshot.nodes()) {
            if (!PaperGraphSchema.TYPE_BOARD.equals(node.knowledgeType())) {
                continue;
            }
            String board = PaperGraphSchema.normalizeBoard(node.board());
            if (board == null) {
                errors.add("一级板块节点缺少有效板块编码：「" + safe(node.title()) + "」");
                continue;
            }
            if (boards.putIfAbsent(board, node) != null) {
                errors.add("一级板块重复：" + board);
            }
            if (root != null && !Objects.equals(node.parentId(), root.id())) {
                errors.add("一级板块「" + safe(node.title()) + "」必须直接归属中心论文");
            }
        }
        for (var board : PaperGraphSchema.boards()) {
            if (!boards.containsKey(board.code())) {
                errors.add("缺少固定一级板块：" + board.label() + "（" + board.code() + "）");
            }
        }

        Map<Long, List<SnapshotRelation>> hierarchyByTarget = new HashMap<>();
        for (SnapshotRelation relation : snapshot.relations()) {
            if (isHierarchy(relation)) {
                hierarchyByTarget.computeIfAbsent(relation.targetNodeId(), key -> new ArrayList<>())
                        .add(relation);
            }
        }

        for (SnapshotNode node : snapshot.nodes()) {
            boolean isRoot = PaperGraphSchema.TYPE_PAPER.equals(node.knowledgeType());
            boolean isBoard = PaperGraphSchema.TYPE_BOARD.equals(node.knowledgeType());
            if (isRoot) {
                if (!hierarchyByTarget.getOrDefault(node.id(), List.of()).isEmpty()) {
                    errors.add("中心论文节点不应存在上级层级关系");
                }
                continue;
            }
            if (isBoard) {
                validateHierarchyLink(node, nodeById, hierarchyByTarget, errors);
                continue;
            }
            String board = PaperGraphSchema.normalizeBoard(node.board());
            String label = "节点「" + safe(node.title()) + "」";
            if (board == null) {
                errors.add(label + "缺少有效板块归属");
            }
            if (safe(node.title()).isBlank()) {
                errors.add("存在标题为空的节点");
            }
            if (safe(node.content()).isBlank()) {
                errors.add(label + "缺少内容");
            }
            if (board != null && !PaperGraphSchema.isValidKnowledgeType(board, node.knowledgeType())) {
                errors.add(label + "的知识类型「" + safe(node.knowledgeType()) + "」不属于板块 " + board);
            }
            if (!PaperGraphSchema.isClaimNature(node.claimNature())) {
                errors.add(label + "的陈述性质无效");
            }
            if (PaperGraphSchema.requiresMethodNature(node.knowledgeType())) {
                if (node.methodNature() == null) {
                    errors.add(label + "是方法类节点，必须区分方法性质（原创/改进/直接采用/参考借鉴）");
                } else if (!PaperGraphSchema.isMethodNature(node.methodNature())) {
                    errors.add(label + "的方法性质无效");
                }
            } else if (node.methodNature() != null && !PaperGraphSchema.isMethodNature(node.methodNature())) {
                errors.add(label + "的方法性质无效");
            }
            SnapshotNode parent = node.parentId() == null ? null : nodeById.get(node.parentId());
            if (parent == null) {
                errors.add(label + "缺少有效上级节点");
            } else if (PaperGraphSchema.TYPE_PAPER.equals(parent.knowledgeType())) {
                errors.add(label + "不能直接挂在中心论文下，应归属一级板块");
            } else if (board != null && !Objects.equals(parent.board(), node.board())) {
                errors.add(label + "的上级节点与自身不在同一板块");
            }
            if (createsCycle(node, nodeById)) {
                errors.add(label + "的层级归属存在循环");
            }
            validateHierarchyLink(node, nodeById, hierarchyByTarget, errors);
            if (snapshot.evidenceOfNode(node.id()).isEmpty()) {
                errors.add(label + "缺少原文证据");
            }
        }
    }

    private static void validateHierarchyLink(SnapshotNode node, Map<Long, SnapshotNode> nodeById,
                                              Map<Long, List<SnapshotRelation>> hierarchyByTarget,
                                              List<String> errors) {
        List<SnapshotRelation> incoming = hierarchyByTarget.getOrDefault(node.id(), List.of());
        if (incoming.size() != 1) {
            errors.add("节点「" + safe(node.title()) + "」的层级归属关系数量异常，应为 1 条");
            return;
        }
        SnapshotRelation relation = incoming.get(0);
        if (!Objects.equals(relation.sourceNodeId(), node.parentId())) {
            errors.add("节点「" + safe(node.title()) + "」的层级归属关系与父子结构不一致");
        }
        if (!nodeById.containsKey(relation.sourceNodeId())) {
            errors.add("节点「" + safe(node.title()) + "」的上级节点不存在");
        }
    }

    private static void validateRelations(Snapshot snapshot, Map<Long, SnapshotNode> nodeById,
                                          Map<Long, SnapshotRelation> relationById,
                                          List<String> errors) {
        for (SnapshotRelation relation : snapshot.relations()) {
            boolean hierarchy = isHierarchy(relation);
            boolean semantic = KnowledgeRelationTypes.Category.SEMANTIC.name()
                    .equals(relation.relationKind());
            if (!hierarchy && !semantic) {
                errors.add("存在未知类别的关系：" + safe(relation.relationType()));
                continue;
            }
            if (hierarchy) {
                if (!KnowledgeRelationTypes.HIERARCHY_CODE.equals(relation.relationType())) {
                    errors.add("层级归属关系的类型必须为 HIERARCHY");
                }
                if (!nodeById.containsKey(relation.sourceNodeId())
                        || !nodeById.containsKey(relation.targetNodeId())) {
                    errors.add("层级归属关系指向不存在的节点");
                }
                continue;
            }
            String type = relation.relationType();
            if (!KnowledgeRelationTypes.isControlledSemantic(type)) {
                errors.add("语义关联类型不在受控六类范围内：" + safe(type));
                continue;
            }
            SnapshotNode source = nodeById.get(relation.sourceNodeId());
            SnapshotNode target = nodeById.get(relation.targetNodeId());
            String label = "语义关联「" + KnowledgeRelationTypes.labelOf(type,
                    KnowledgeRelationTypes.MODEL_CONTROLLED) + "」";
            if (source == null || target == null) {
                errors.add(label + "指向不存在的节点");
                continue;
            }
            if (Objects.equals(relation.sourceNodeId(), relation.targetNodeId())) {
                errors.add(label + "不能连接同一节点");
            }
            if (safe(relation.description()).isBlank()) {
                errors.add(label + "缺少关系说明");
            }
            List<SnapshotEvidence> evidence = snapshot.evidenceOfRelation(relation.id());
            if (evidence.isEmpty()) {
                errors.add(label + "缺少原文证据（没有证据的关系不得进入正式图谱）");
                continue;
            }
            if (relation.evidenceNature() != null
                    && !PaperGraphSchema.isEvidenceNature(relation.evidenceNature())) {
                errors.add(label + "的证据性质无效");
            }
            if (PaperGraphSchema.EVIDENCE_INFERRED.equals(relation.evidenceNature())
                    && evidence.stream().noneMatch(item -> !safe(item.reasoning()).isBlank())) {
                errors.add(label + "为推理证据，必须提供推理依据");
            }
            if (relation.evidenceNature() == null
                    && evidence.stream().allMatch(item -> PaperGraphSchema.EVIDENCE_INFERRED
                    .equals(item.evidenceNature()))) {
                errors.add(label + "缺少证据性质");
            }
            if (!relationById.containsKey(relation.id())) {
                errors.add(label + "标识缺失");
            }
        }
    }

    private static void validateEvidence(Snapshot snapshot, Map<Long, SnapshotNode> nodeById,
                                         Map<Long, SnapshotRelation> relationById,
                                         List<String> errors) {
        for (SnapshotEvidence evidence : snapshot.evidence()) {
            boolean hasNode = evidence.nodeId() != null;
            boolean hasRelation = evidence.relationId() != null;
            if (hasNode == hasRelation) {
                errors.add("证据必须且只能绑定一个节点或关系");
                continue;
            }
            if (hasNode && !nodeById.containsKey(evidence.nodeId())) {
                errors.add("证据指向不存在的节点");
            }
            if (hasRelation && !relationById.containsKey(evidence.relationId())) {
                errors.add("证据指向不存在的关系");
            }
            if (!PaperGraphSchema.isEvidenceNature(evidence.evidenceNature())) {
                errors.add("证据性质无效（必须为直接证据或推理证据）");
            }
            if (evidence.sourceKind() == null
                    || !PaperGraphSchema.normalizeSourceKind(evidence.sourceKind())
                    .equals(evidence.sourceKind())) {
                errors.add("证据来源类型无效（必须为段落/图/表/公式）");
            }
            if (PaperGraphSchema.EVIDENCE_INFERRED.equals(evidence.evidenceNature())
                    && safe(evidence.reasoning()).isBlank()) {
                errors.add("推理证据缺少推理依据");
            }
            if (PaperGraphSchema.EVIDENCE_DIRECT.equals(evidence.evidenceNature())
                    && safe(evidence.evidenceText()).isBlank()
                    && safe(evidence.section()).isBlank()
                    && evidence.pageNumber() == null) {
                errors.add("直接证据缺少原文片段、章节或页码");
            }
            if (evidence.evidenceLevel() != null
                    && !PaperGraphSchema.LEVEL_SUPPORTED.equals(evidence.evidenceLevel())
                    && !PaperGraphSchema.LEVEL_TO_VERIFY.equals(evidence.evidenceLevel())) {
                errors.add("证据程度无效（必须为有证据支持或待进一步验证）");
            }
        }
    }

    private static void validateLimitations(Snapshot snapshot, Map<Long, SnapshotNode> nodeById,
                                            List<String> errors) {
        for (SnapshotNode node : snapshot.nodes()) {
            if (!PaperGraphSchema.BOARD_LIMITATION.equals(node.board())
                    || PaperGraphSchema.TYPE_BOARD.equals(node.knowledgeType())) {
                continue;
            }
            String label = "局限节点「" + safe(node.title()) + "」";
            List<SnapshotEvidence> evidence = snapshot.evidenceOfNode(node.id());
            if (PaperGraphSchema.CLAIM_AUTHOR.equals(node.claimNature())) {
                boolean hasDirect = evidence.stream()
                        .anyMatch(item -> PaperGraphSchema.EVIDENCE_DIRECT.equals(item.evidenceNature()));
                if (!hasDirect) {
                    errors.add(label + "标注为作者明确指出，但缺少直接证据");
                }
            } else if (PaperGraphSchema.CLAIM_AI.equals(node.claimNature())) {
                Map<String, Object> attributes = parseAttributes(node.attributesJson());
                String level = PaperGraphSchema.normalizeEvidenceLevel(
                        stringValue(attributes.get("evidenceLevel")));
                if (level == null) {
                    for (SnapshotEvidence item : evidence) {
                        if (item.evidenceLevel() != null) {
                            level = PaperGraphSchema.normalizeEvidenceLevel(item.evidenceLevel());
                            if (level != null) {
                                break;
                            }
                        }
                    }
                }
                if (level == null) {
                    errors.add(label + "属于 AI 分析，必须标记证据程度（有证据支持/待进一步验证）");
                }
                boolean basis = !stringValue(attributes.get("analysisBasis")).isBlank()
                        || evidence.stream().anyMatch(item -> !safe(item.reasoning()).isBlank());
                if (!basis) {
                    errors.add(label + "属于 AI 分析，必须说明分析依据");
                }
            }
        }
    }

    private static boolean createsCycle(SnapshotNode node, Map<Long, SnapshotNode> nodeById) {
        Set<Long> visited = new HashSet<>();
        SnapshotNode current = node;
        while (current != null && current.parentId() != null) {
            if (!visited.add(current.id())) {
                return true;
            }
            if (Objects.equals(current.parentId(), node.id())) {
                return true;
            }
            current = nodeById.get(current.parentId());
        }
        return false;
    }

    private static boolean isHierarchy(SnapshotRelation relation) {
        return KnowledgeRelationTypes.Category.HIERARCHY.name().equals(relation.relationKind())
                || KnowledgeRelationTypes.HIERARCHY_CODE.equals(relation.relationType());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseAttributes(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        Map<String, Object> parsed = JsonUtils.fromJson(json, Map.class);
        return parsed == null ? Map.of() : parsed;
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
