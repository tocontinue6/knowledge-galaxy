package com.researchos.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.graph.projection.GraphProjectionEventPublisher;
import com.researchos.knowledge.dto.KnowledgeDuplicateItem;
import com.researchos.knowledge.dto.KnowledgeResponse;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 重复知识人工确认：合并只追加来源证据、不迁移关系；合并与撤销都保留可追溯快照。
 */
@Service
public class KnowledgeDedupReviewService {

    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeSourceMapper sourceMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final KnowledgeService knowledgeService;
    private final ProjectAccessGuard accessGuard;
    private final AuditService auditService;
    private final GraphProjectionEventPublisher eventPublisher;

    public KnowledgeDedupReviewService(KnowledgeItemMapper itemMapper, KnowledgeSourceMapper sourceMapper,
                                       KnowledgeRelationMapper relationMapper,
                                       KnowledgeService knowledgeService,
                                       ProjectAccessGuard accessGuard, AuditService auditService,
                                       GraphProjectionEventPublisher eventPublisher) {
        this.itemMapper = itemMapper;
        this.sourceMapper = sourceMapper;
        this.relationMapper = relationMapper;
        this.knowledgeService = knowledgeService;
        this.accessGuard = accessGuard;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 重复候选列表。status=MERGED 时返回已合并节点（含已软删除行），供撤销使用。
     */
    public List<KnowledgeDuplicateItem> listDuplicates(Long projectId, Long userId, String roleCode,
                                                       String status) {
        accessGuard.require(projectId, userId, roleCode);
        String normalized = status == null ? "" : status.trim().toUpperCase();
        LambdaQueryWrapper<KnowledgeItem> wrapper = new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .orderByDesc(KnowledgeItem::getId);
        if ("MERGED".equals(normalized)) {
            wrapper.eq(KnowledgeItem::getDedupStatus, "MERGED").apply("deleted = id");
        } else {
            wrapper.eq(KnowledgeItem::getDeleted, 0L);
            if ("POSSIBLE_DUP".equals(normalized) || "CONFIRMED_DUP".equals(normalized)) {
                wrapper.eq(KnowledgeItem::getDedupStatus, normalized);
            } else {
                wrapper.in(KnowledgeItem::getDedupStatus, "POSSIBLE_DUP", "CONFIRMED_DUP");
            }
        }
        List<KnowledgeItem> rows = itemMapper.selectList(wrapper);
        if (rows.isEmpty()) {
            return List.of();
        }

        Set<Long> canonicalIds = new HashSet<>();
        rows.forEach(row -> {
            if (row.getDuplicateOfId() != null) {
                canonicalIds.add(row.getDuplicateOfId());
            }
        });
        Map<Long, String> canonicalTitles = new HashMap<>();
        if (!canonicalIds.isEmpty()) {
            itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                            .in(KnowledgeItem::getId, canonicalIds))
                    .forEach(item -> canonicalTitles.put(item.getId(), item.getTitle()));
        }

        Set<Long> ids = new HashSet<>();
        rows.forEach(row -> ids.add(row.getId()));
        Map<Long, Integer> sourceCounts = new HashMap<>();
        sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .in(KnowledgeSource::getKnowledgeId, ids)
                        .eq(KnowledgeSource::getDeleted, 0L))
                .forEach(source -> sourceCounts.merge(source.getKnowledgeId(), 1, Integer::sum));

        return rows.stream().map(row -> new KnowledgeDuplicateItem(
                row.getId(), row.getTitle(), row.getKnowledgeType(), row.getContent(),
                row.getDedupStatus(), row.getDuplicateOfId(),
                row.getDuplicateOfId() == null ? null
                        : canonicalTitles.getOrDefault(row.getDuplicateOfId(), "未知节点"),
                sourceCounts.getOrDefault(row.getId(), 0), row.getConfidence(),
                row.getCreatedAt())).toList();
    }

    /**
     * 人工确认合并：来源证据移动到主节点，关系仅隐藏不迁移，重复节点软删除并记录合并快照。
     */
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse confirmMerge(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem duplicate = requireActive(knowledgeId, userId, roleCode);
        if (!"POSSIBLE_DUP".equals(duplicate.getDedupStatus())
                && !"CONFIRMED_DUP".equals(duplicate.getDedupStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该知识不是待确认的重复节点");
        }
        Long canonicalId = duplicate.getDuplicateOfId();
        if (canonicalId == null || canonicalId.equals(knowledgeId)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "缺少主节点，无法合并");
        }
        KnowledgeItem canonical = itemMapper.selectById(canonicalId);
        if (canonical == null || (canonical.getDeleted() != null && canonical.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "主节点不存在或已删除");
        }
        if (!duplicate.getProjectId().equals(canonical.getProjectId())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "主节点不属于当前项目");
        }
        if ("MERGED".equals(canonical.getDedupStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "主节点已被合并，请先撤销");
        }

        Set<String> canonicalKeys = sourceKeys(sourceMapper.selectList(
                new LambdaQueryWrapper<KnowledgeSource>()
                        .eq(KnowledgeSource::getKnowledgeId, canonicalId)
                        .eq(KnowledgeSource::getDeleted, 0L)));
        List<Long> movedSourceIds = new ArrayList<>();
        List<KnowledgeSource> sources = sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                .eq(KnowledgeSource::getKnowledgeId, knowledgeId)
                .eq(KnowledgeSource::getDeleted, 0L));
        for (KnowledgeSource source : sources) {
            if (!canonicalKeys.add(sourceKey(source))) {
                continue;
            }
            sourceMapper.update(null, new LambdaUpdateWrapper<KnowledgeSource>()
                    .eq(KnowledgeSource::getId, source.getId())
                    .set(KnowledgeSource::getKnowledgeId, canonicalId));
            movedSourceIds.add(source.getId());
        }

        List<Long> hiddenRelationIds = new ArrayList<>();
        List<KnowledgeRelation> hiddenApprovedRelations = new ArrayList<>();
        List<KnowledgeRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, duplicate.getProjectId())
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .and(w -> w.eq(KnowledgeRelation::getSourceKnowledgeId, knowledgeId)
                                .or().eq(KnowledgeRelation::getTargetKnowledgeId, knowledgeId)));
        for (KnowledgeRelation relation : relations) {
            relationMapper.update(null, new LambdaUpdateWrapper<KnowledgeRelation>()
                    .eq(KnowledgeRelation::getId, relation.getId())
                    .set(KnowledgeRelation::getDeleted, relation.getId()));
            hiddenRelationIds.add(relation.getId());
            if ("APPROVED".equals(relation.getReviewStatus())) {
                hiddenApprovedRelations.add(relation);
            }
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sourceIds", movedSourceIds);
        meta.put("relationIds", hiddenRelationIds);
        KnowledgeItem patch = new KnowledgeItem();
        patch.setId(knowledgeId);
        patch.setDedupStatus("MERGED");
        patch.setDedupMergeMeta(JsonUtils.toJson(meta));
        patch.setDeleted(knowledgeId);
        patch.setUpdatedBy(userId);
        itemMapper.updateById(patch);

        GraphProjectionEventPublisher.Batch batch = eventPublisher.batch(duplicate.getProjectId());
        batch.nodeDelete(knowledgeId);
        hiddenApprovedRelations.forEach(relation -> batch.relationDelete(relation.getId(),
                duplicate.getProjectId(), relation.getSourceKnowledgeId(), relation.getTargetKnowledgeId()));
        batch.commit();

        auditService.record(userId, "KNOWLEDGE_DEDUP_MERGE", "KNOWLEDGE", knowledgeId,
                Map.of("canonicalId", canonicalId, "movedSources", movedSourceIds.size(),
                        "hiddenRelations", hiddenRelationIds.size()));
        return knowledgeService.get(canonicalId, userId, roleCode);
    }

    /**
     * 保留独立：清除重复指向，节点继续参与图谱与审核。
     */
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse dismiss(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem item = requireActive(knowledgeId, userId, roleCode);
        if (!"POSSIBLE_DUP".equals(item.getDedupStatus())
                && !"CONFIRMED_DUP".equals(item.getDedupStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该知识不是待确认的重复节点");
        }
        itemMapper.update(null, new LambdaUpdateWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getId, knowledgeId)
                .set(KnowledgeItem::getDedupStatus, "UNIQUE")
                .set(KnowledgeItem::getDuplicateOfId, null)
                .set(KnowledgeItem::getUpdatedBy, userId));
        auditService.record(userId, "KNOWLEDGE_DEDUP_DISMISS", "KNOWLEDGE", knowledgeId,
                Map.of("duplicateOfId", item.getDuplicateOfId() == null ? 0L : item.getDuplicateOfId()));
        return knowledgeService.get(knowledgeId, userId, roleCode);
    }

    /**
     * 撤销合并：按合并快照把来源证据与关系移回，并恢复节点。
     */
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse undoMerge(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem item = itemMapper.selectById(knowledgeId);
        if (item == null || !"MERGED".equals(item.getDedupStatus())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "未找到可撤销的合并记录");
        }
        accessGuard.require(item.getProjectId(), userId, roleCode);
        Long canonicalId = item.getDuplicateOfId();

        Map<?, ?> meta = JsonUtils.fromJson(item.getDedupMergeMeta(), Map.class);
        List<Long> restoredRelationIds = new ArrayList<>();
        if (meta != null) {
            for (Long sourceId : longList(meta.get("sourceIds"))) {
                LambdaUpdateWrapper<KnowledgeSource> wrapper = new LambdaUpdateWrapper<KnowledgeSource>()
                        .eq(KnowledgeSource::getId, sourceId)
                        .set(KnowledgeSource::getKnowledgeId, knowledgeId);
                if (canonicalId != null) {
                    wrapper.eq(KnowledgeSource::getKnowledgeId, canonicalId);
                }
                sourceMapper.update(null, wrapper);
            }
            for (Long relationId : longList(meta.get("relationIds"))) {
                int restored = relationMapper.update(null, new LambdaUpdateWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getId, relationId)
                        .eq(KnowledgeRelation::getDeleted, relationId)
                        .set(KnowledgeRelation::getDeleted, 0L));
                if (restored > 0) {
                    restoredRelationIds.add(relationId);
                }
            }
        }

        itemMapper.update(null, new LambdaUpdateWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getId, knowledgeId)
                .set(KnowledgeItem::getDeleted, 0L)
                .set(KnowledgeItem::getDedupStatus, "CONFIRMED_DUP")
                .set(KnowledgeItem::getDedupMergeMeta, null)
                .set(KnowledgeItem::getUpdatedBy, userId));
        GraphProjectionEventPublisher.Batch batch = eventPublisher.batch(item.getProjectId());
        batch.nodeUpsert(itemMapper.selectById(knowledgeId));
        for (Long relationId : restoredRelationIds) {
            KnowledgeRelation restored = relationMapper.selectById(relationId);
            if (restored != null && "APPROVED".equals(restored.getReviewStatus())
                    && (restored.getDeleted() == null || restored.getDeleted() == 0L)) {
                batch.relationUpsert(restored);
            }
        }
        batch.commit();
        auditService.record(userId, "KNOWLEDGE_DEDUP_UNDO", "KNOWLEDGE", knowledgeId,
                Map.of("canonicalId", canonicalId == null ? 0L : canonicalId));
        return knowledgeService.get(knowledgeId, userId, roleCode);
    }

    private KnowledgeItem requireActive(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem item = itemMapper.selectById(knowledgeId);
        if (item == null || (item.getDeleted() != null && item.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识条目不存在或已删除");
        }
        accessGuard.require(item.getProjectId(), userId, roleCode);
        return item;
    }

    private Set<String> sourceKeys(List<KnowledgeSource> sources) {
        Set<String> keys = new HashSet<>();
        sources.forEach(source -> keys.add(sourceKey(source)));
        return keys;
    }

    /** 来源证据去重键：同一篇论文、同一块、同一页且原文相同的证据不重复迁移 */
    private String sourceKey(KnowledgeSource source) {
        return source.getPaperId() + "|" + source.getChunkId() + "|" + source.getPageNumber() + "|"
                + (source.getEvidenceText() == null ? "" : source.getEvidenceText().trim());
    }

    private List<Long> longList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Long> result = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Number number) {
                result.add(number.longValue());
            } else if (element instanceof String text && !text.isBlank()) {
                try {
                    result.add(Long.parseLong(text.trim()));
                } catch (NumberFormatException ignored) {
                    // 忽略无法解析的历史快照项
                }
            }
        }
        return result;
    }
}
