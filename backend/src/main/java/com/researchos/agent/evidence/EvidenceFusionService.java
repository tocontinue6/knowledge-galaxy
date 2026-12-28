package com.researchos.agent.evidence;

import com.researchos.agent.task.EvidenceBudgetProfile;
import com.researchos.agent.task.TaskPolicy;
import com.researchos.agent.tool.ToolContext;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.retrieval.dto.RetrievalItem;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 证据融合：合并原文分块、已审核知识、知识关系与关系证据，统一去重、排序、预算分配，
 * 并通过 EvidenceAssessor 给出任务相关的充分性评估与冲突信号。
 * 关系类型不做枚举判断，只按"是否可回溯原文"排序；预算只读取 EvidenceBudgetProfile，不复制第二套融合算法。
 */
@Service
public class EvidenceFusionService {

    private static final int MAX_ITEM_TEXT = 800;
    private static final String KIND_CHUNK = "chunk";
    private static final String KIND_KNOWLEDGE = "knowledge";
    private static final String KIND_RELATION = "relation";
    private static final String KIND_RELATION_EVIDENCE = "relationEvidence";

    private final EvidenceProperties properties;
    private final EvidenceAssessor assessor;

    public EvidenceFusionService(EvidenceProperties properties, EvidenceAssessor assessor) {
        this.properties = properties;
        this.assessor = assessor;
    }

    /** 兼容入口：使用现网 QA 默认档案与默认策略（预算值来自 EvidenceProperties） */
    public EvidenceBundle fuse(ToolContext context) {
        return fuse(context, defaultProfile(), TaskPolicy.QA_DEFAULT);
    }

    public EvidenceBundle fuse(ToolContext context, EvidenceBudgetProfile profile, TaskPolicy policy) {
        if (context == null) {
            return EvidenceBundle.empty();
        }
        EvidenceBudgetProfile budget = profile == null ? defaultProfile() : profile;
        Map<String, EvidenceItem> unique = new LinkedHashMap<>();
        for (RetrievalItem item : context.getRetrievalItems()) {
            EvidenceItem evidence = fromRetrieval(item);
            if (evidence != null) {
                unique.putIfAbsent(evidence.dedupKey(), evidence);
            }
        }
        for (KnowledgeItem item : context.getKnowledgeItems()) {
            EvidenceItem evidence = fromKnowledge(item);
            if (evidence != null) {
                unique.putIfAbsent(evidence.dedupKey(), evidence);
            }
        }
        for (EvidenceItem item : context.getEvidenceItems()) {
            unique.putIfAbsent(item.dedupKey(), item);
        }

        List<EvidenceItem> chunks = sorted(unique, EvidenceItem.Kind.CHUNK,
                Comparator.comparingDouble(EvidenceItem::score).reversed()
                        .thenComparing(EvidenceItem::refId, Comparator.nullsLast(Long::compareTo)));
        List<EvidenceItem> relations = sorted(unique, EvidenceItem.Kind.RELATION,
                Comparator.comparing((EvidenceItem item) -> item.hasOriginalEvidence()).reversed()
                        .thenComparing(Comparator.comparingDouble(EvidenceItem::score).reversed()));
        List<EvidenceItem> knowledge = sorted(unique, EvidenceItem.Kind.KNOWLEDGE,
                Comparator.comparingDouble(EvidenceItem::score).reversed()
                        .thenComparing(EvidenceItem::refId, Comparator.nullsLast(Long::compareTo)));
        List<EvidenceItem> relationEvidence = sorted(unique, EvidenceItem.Kind.RELATION_EVIDENCE,
                Comparator.comparingDouble(EvidenceItem::score).reversed()
                        .thenComparing(EvidenceItem::refId, Comparator.nullsLast(Long::compareTo)));

        RenderState state = new RenderState(budget.maxTotalChars());
        renderChunks(state, chunks, budget.maxChunkChars());
        renderRelations(state, relations, budget.maxRelationChars());
        renderKnowledge(state, knowledge, budget.maxKnowledgeChars());
        renderRelationEvidence(state, relationEvidence, budget.maxRelationEvidenceChars());

        List<EvidenceBundle.Conflict> conflicts = detectConflicts(relations);
        boolean budgetExhausted = state.budgetExhausted || context.isToolBudgetExhausted();
        EvidenceFacts facts = new EvidenceFacts(
                state.included.size(), state.countChunk, state.countKnowledge, state.countRelation,
                state.countRelationEvidence, unique.size(), topIncludedChunkScore(state),
                state.truncated, budgetExhausted, !conflicts.isEmpty(),
                context.getUserOverview(), context.getQuery());
        EvidenceAssessment assessment = assessor.assess(facts, policy, budget);
        Map<String, Integer> counts = Map.of(
                KIND_CHUNK, state.countChunk,
                KIND_KNOWLEDGE, state.countKnowledge,
                KIND_RELATION, state.countRelation,
                KIND_RELATION_EVIDENCE, state.countRelationEvidence);
        return new EvidenceBundle(state.included, counts, state.refKinds, state.truncated,
                budgetExhausted, assessment, conflicts, state.builder.toString().trim());
    }

    private EvidenceBudgetProfile defaultProfile() {
        return new EvidenceBudgetProfile("QA", properties.getTotalChars(), properties.getChunkChars(),
                properties.getRelationChars(), properties.getKnowledgeChars(),
                properties.getRelationEvidenceChars(), properties.getMinHits(), properties.getMinScore());
    }

    private EvidenceItem fromRetrieval(RetrievalItem item) {
        if (item == null) {
            return null;
        }
        if ("CHUNK".equals(item.type()) && item.chunkId() != null) {
            return new EvidenceItem(EvidenceItem.Kind.CHUNK, item.chunkId(), item.paperId(),
                    item.chunkId(), null, null, item.pageNumber(), item.sectionTitle(), item.text(),
                    item.score(), Map.of());
        }
        if ("KNOWLEDGE".equals(item.type()) && item.knowledgeId() != null) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("knowledgeType", safe(item.knowledgeType()));
            return new EvidenceItem(EvidenceItem.Kind.KNOWLEDGE, item.knowledgeId(), null, null,
                    item.knowledgeId(), null, null, item.title(), item.text(), item.score(), meta);
        }
        return null;
    }

    private EvidenceItem fromKnowledge(KnowledgeItem item) {
        if (item == null || item.getId() == null) {
            return null;
        }
        double score = item.getConfidence() == null ? 0.5 : item.getConfidence().doubleValue();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("knowledgeType", safe(item.getKnowledgeType()));
        return new EvidenceItem(EvidenceItem.Kind.KNOWLEDGE, item.getId(), null, null, item.getId(),
                null, null, safe(item.getTitle()), safe(item.getContent()), score, meta);
    }

    private List<EvidenceItem> sorted(Map<String, EvidenceItem> unique, EvidenceItem.Kind kind,
                                      Comparator<EvidenceItem> comparator) {
        return unique.values().stream()
                .filter(item -> item.kind() == kind)
                .sorted(comparator)
                .toList();
    }

    private void renderChunks(RenderState state, List<EvidenceItem> chunks, int kindBudget) {
        int used = 0;
        for (EvidenceItem chunk : chunks) {
            String block = "[" + (state.nextRef) + "] 原文｜文献#" + safe(chunk.paperId())
                    + " 第" + safe(chunk.pageNumber()) + "页\n"
                    + truncate(chunk.text()) + "\n\n";
            if (!state.canAppend(block, used, kindBudget)) {
                state.truncated = true;
                return;
            }
            state.append(block, EvidenceItem.Kind.CHUNK, chunk);
            used += block.length();
            state.countChunk++;
        }
    }

    private void renderRelations(RenderState state, List<EvidenceItem> relations, int kindBudget) {
        int used = 0;
        for (EvidenceItem relation : relations) {
            String block = relationBlock(state.nextRelationRef, relation);
            if (!state.canAppend(block, used, kindBudget)) {
                state.truncated = true;
                return;
            }
            state.appendRelation(block, relation);
            used += block.length();
            state.countRelation++;
        }
    }

    private void renderKnowledge(RenderState state, List<EvidenceItem> knowledge, int kindBudget) {
        int used = 0;
        for (EvidenceItem item : knowledge) {
            String type = String.valueOf(item.meta().getOrDefault("knowledgeType", ""));
            String block = "[" + (state.nextRef) + "] 知识｜知识#" + item.refId() + " " + item.title()
                    + (type.isBlank() ? "" : "（" + type + "）") + "\n"
                    + truncate(item.text()) + "\n\n";
            if (!state.canAppend(block, used, kindBudget)) {
                state.truncated = true;
                return;
            }
            state.append(block, EvidenceItem.Kind.KNOWLEDGE, item);
            used += block.length();
            state.countKnowledge++;
        }
    }

    private void renderRelationEvidence(RenderState state, List<EvidenceItem> evidences,
                                        int kindBudget) {
        int used = 0;
        for (EvidenceItem evidence : evidences) {
            String block = "[E" + (state.nextEvidenceRef) + "] 关系证据｜文献#"
                    + safe(evidence.paperId()) + " 第" + safe(evidence.pageNumber()) + "页\n"
                    + truncate(evidence.text()) + "\n\n";
            if (!state.canAppend(block, used, kindBudget)) {
                state.truncated = true;
                return;
            }
            state.appendRelationEvidence(block, evidence);
            used += block.length();
            state.countRelationEvidence++;
        }
    }

    private String relationBlock(int ref, EvidenceItem item) {
        String source = stringMeta(item, "sourceTitle");
        String target = stringMeta(item, "targetTitle");
        String type = stringMeta(item, "relationType");
        String label = stringMeta(item, "label");
        String typeText = label.isBlank() ? type : type + "｜" + label;
        StringBuilder builder = new StringBuilder();
        builder.append("[R").append(ref).append("] 关系｜")
                .append(source.isBlank() ? "实体#" + safe(item.meta().get("sourceId")) : source)
                .append(" —[").append(typeText.isBlank() ? "关系" : typeText).append("]→ ")
                .append(target.isBlank() ? "实体#" + safe(item.meta().get("targetId")) : target)
                .append("\n");
        builder.append("置信度 ").append(format(item.score()))
                .append("｜").append(defaultText(stringMeta(item, "judgmentType"), "未标注"))
                .append("｜来源文献#").append(safe(item.paperId()))
                .append(" 第").append(safe(item.pageNumber())).append("页\n");
        String description = stringMeta(item, "description");
        if (!description.isBlank()) {
            builder.append("描述：").append(truncate(description)).append("\n");
        }
        if (!item.text().isBlank()) {
            builder.append("证据：「").append(truncate(item.text())).append("」\n");
        }
        return builder.append("\n").toString();
    }

    /** 冲突信号：同一对实体存在方向相反的关系；不依赖关系类型枚举 */
    private List<EvidenceBundle.Conflict> detectConflicts(List<EvidenceItem> relations) {
        Map<String, Set<Long>> directions = new LinkedHashMap<>();
        Map<String, EvidenceItem> sample = new LinkedHashMap<>();
        for (EvidenceItem relation : relations) {
            Long sourceId = longMeta(relation, "sourceId");
            Long targetId = longMeta(relation, "targetId");
            if (sourceId == null || targetId == null) {
                continue;
            }
            String pairKey = Math.min(sourceId, targetId) + ":" + Math.max(sourceId, targetId);
            directions.computeIfAbsent(pairKey, key -> new LinkedHashSet<>()).add(sourceId);
            sample.putIfAbsent(pairKey, relation);
        }
        List<EvidenceBundle.Conflict> conflicts = new ArrayList<>();
        for (Map.Entry<String, Set<Long>> entry : directions.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            EvidenceItem relation = sample.get(entry.getKey());
            conflicts.add(new EvidenceBundle.Conflict(entry.getKey(),
                    stringMeta(relation, "sourceTitle"), stringMeta(relation, "targetTitle"),
                    stringMeta(relation, "relationType"), stringMeta(relation, "label")));
        }
        return conflicts;
    }

    private double topIncludedChunkScore(RenderState state) {
        return state.included.stream()
                .filter(item -> item.kind() == EvidenceItem.Kind.CHUNK)
                .mapToDouble(EvidenceItem::score)
                .max()
                .orElse(0d);
    }

    private String stringMeta(EvidenceItem item, String key) {
        Object value = item.meta().get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private Long longMeta(EvidenceItem item, String key) {
        Object value = item.meta().get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String defaultText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }

    private String safe(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > MAX_ITEM_TEXT ? text.substring(0, MAX_ITEM_TEXT) : text;
    }

    /** 渲染状态：编号、预算与计数 */
    private final class RenderState {

        private final int totalBudget;
        private final StringBuilder builder = new StringBuilder();
        private final List<EvidenceItem> included = new ArrayList<>();
        private final Map<Integer, EvidenceItem.Kind> refKinds = new LinkedHashMap<>();
        private int nextRef = 1;
        private int nextRelationRef = 1;
        private int nextEvidenceRef = 1;
        private int countChunk;
        private int countKnowledge;
        private int countRelation;
        private int countRelationEvidence;
        private boolean truncated;
        private boolean budgetExhausted;

        private RenderState(int totalBudget) {
            this.totalBudget = totalBudget;
        }

        private boolean canAppend(String block, int usedInKind, int kindBudget) {
            if (usedInKind + block.length() > kindBudget) {
                return false;
            }
            if (builder.length() + block.length() > totalBudget) {
                budgetExhausted = true;
                return false;
            }
            return true;
        }

        private void append(String block, EvidenceItem.Kind kind, EvidenceItem item) {
            builder.append(block);
            included.add(item);
            refKinds.put(nextRef, kind);
            nextRef++;
        }

        private void appendRelation(String block, EvidenceItem item) {
            builder.append(block);
            included.add(item);
            nextRelationRef++;
        }

        private void appendRelationEvidence(String block, EvidenceItem item) {
            builder.append(block);
            included.add(item);
            nextEvidenceRef++;
        }
    }
}
