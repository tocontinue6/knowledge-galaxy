package com.researchos.graph.projection;

import com.researchos.graph.KnowledgeGraphProperties;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.graph.projection.mapper.GraphOutboxMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 图谱投影事件发布器：在业务写入的同一事务内自增 projection_version 并写入 Outbox。
 *
 * <p>批次内顺序固定为：节点 upsert → 节点 delete → 关系 delete → 关系 upsert，
 * 保证消费者先建节点再建关系。关系仅 APPROVED 且两端节点未删除时才投影。</p>
 */
@Component
public class GraphProjectionEventPublisher {

    private static final int SUMMARY_MAX_LENGTH = 500;

    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final GraphOutboxMapper outboxMapper;
    private final KnowledgeGraphProperties properties;

    public GraphProjectionEventPublisher(KnowledgeItemMapper itemMapper,
                                         KnowledgeRelationMapper relationMapper,
                                         GraphOutboxMapper outboxMapper,
                                         KnowledgeGraphProperties properties) {
        this.itemMapper = itemMapper;
        this.relationMapper = relationMapper;
        this.outboxMapper = outboxMapper;
        this.properties = properties;
    }

    public Batch batch(Long projectId) {
        return new Batch(projectId);
    }

    public void publishNodeUpsert(KnowledgeItem item) {
        batch(item.getProjectId()).nodeUpsert(item).commit();
    }

    public void publishNodeDelete(Long projectId, Long nodeId) {
        batch(projectId).nodeDelete(nodeId).commit();
    }

    public void publishRelationUpsert(KnowledgeRelation relation) {
        batch(relation.getProjectId()).relationUpsert(relation).commit();
    }

    public void publishRelationDelete(KnowledgeRelation relation) {
        batch(relation.getProjectId()).relationDelete(relation.getId(), relation.getProjectId(),
                relation.getSourceKnowledgeId(), relation.getTargetKnowledgeId()).commit();
    }

    /** 同一批次的投影事件，调用 commit 时一次性写入 Outbox */
    public class Batch {

        private final Long projectId;
        private final List<NodeUpsert> nodeUpserts = new ArrayList<>();
        private final List<Long> nodeDeletes = new ArrayList<>();
        private final List<RelationDelete> relationDeletes = new ArrayList<>();
        private final List<KnowledgeRelation> relationUpserts = new ArrayList<>();

        private Batch(Long projectId) {
            this.projectId = projectId;
        }

        public Batch nodeUpsert(KnowledgeItem item) {
            if (item != null && item.getId() != null && isActive(item.getDeleted())) {
                nodeUpserts.add(new NodeUpsert(item));
            }
            return this;
        }

        public Batch nodeDelete(Long nodeId) {
            if (nodeId != null) {
                nodeDeletes.add(nodeId);
            }
            return this;
        }

        public Batch relationDelete(Long relationId, Long relationProjectId, Long sourceId, Long targetId) {
            if (relationId != null) {
                relationDeletes.add(new RelationDelete(relationId,
                        relationProjectId == null ? projectId : relationProjectId, sourceId, targetId));
            }
            return this;
        }

        public Batch relationUpsert(KnowledgeRelation relation) {
            if (relation != null && relation.getId() != null
                    && "APPROVED".equals(relation.getReviewStatus())
                    && isActive(relation.getDeleted())) {
                relationUpserts.add(relation);
            }
            return this;
        }

        public void commit() {
            if (projectId == null) {
                return;
            }
            Set<Long> activeEndpointIds = resolveActiveEndpoints(relationUpserts);
            List<EventDraft> drafts = new ArrayList<>();
            for (NodeUpsert upsert : nodeUpserts) {
                drafts.add(nodeUpsertDraft(upsert.item()));
            }
            for (Long nodeId : nodeDeletes) {
                drafts.add(nodeDeleteDraft(nodeId, projectId));
            }
            for (RelationDelete delete : relationDeletes) {
                drafts.add(relationDeleteDraft(delete));
            }
            for (KnowledgeRelation relation : relationUpserts) {
                if (!activeEndpointIds.contains(relation.getSourceKnowledgeId())
                        || !activeEndpointIds.contains(relation.getTargetKnowledgeId())) {
                    continue;
                }
                drafts.add(relationUpsertDraft(relation));
            }
            if (drafts.isEmpty()) {
                return;
            }
            String batchId = "batch-" + compactUuid();
            int batchSize = drafts.size();
            int maxRetry = properties.getProjection().getMaxRetry();
            LocalDateTime now = LocalDateTime.now();
            for (int index = 0; index < drafts.size(); index++) {
                EventDraft draft = drafts.get(index);
                GraphOutboxEvent event = new GraphOutboxEvent();
                event.setEventId("evt-" + compactUuid());
                event.setProjectId(projectId);
                event.setAggregateType(draft.aggregateType());
                event.setAggregateId(draft.aggregateId());
                event.setAggregateVersion(draft.aggregateVersion());
                event.setEventType(draft.eventType());
                event.setBatchId(batchId);
                event.setBatchSequence(index + 1);
                event.setBatchSize(batchSize);
                event.setPayload(draft.payload());
                event.setStatus("PENDING");
                event.setRetryCount(0);
                event.setMaxRetry(maxRetry);
                event.setCreatedAt(now);
                event.setUpdatedAt(now);
                outboxMapper.insert(event);
            }
        }

        private Set<Long> resolveActiveEndpoints(List<KnowledgeRelation> relations) {
            if (relations.isEmpty()) {
                return Set.of();
            }
            Set<Long> endpointIds = new HashSet<>();
            for (KnowledgeRelation relation : relations) {
                if (relation.getSourceKnowledgeId() != null) {
                    endpointIds.add(relation.getSourceKnowledgeId());
                }
                if (relation.getTargetKnowledgeId() != null) {
                    endpointIds.add(relation.getTargetKnowledgeId());
                }
            }
            Set<Long> active = new HashSet<>();
            if (!endpointIds.isEmpty()) {
                itemMapper.selectBatchIds(endpointIds).forEach(item -> {
                    if (item != null && item.getId() != null && isActive(item.getDeleted())) {
                        active.add(item.getId());
                    }
                });
            }
            return active;
        }
    }

    private EventDraft nodeUpsertDraft(KnowledgeItem item) {
        long version = nextNodeVersion(item.getId());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("mysqlId", String.valueOf(item.getId()));
        payload.put("projectId", String.valueOf(item.getProjectId()));
        payload.put("knowledgeType", item.getKnowledgeType());
        payload.put("title", item.getTitle());
        payload.put("alias", item.getAlias());
        payload.put("reviewStatus", item.getReviewStatus());
        payload.put("confidence", item.getConfidence() == null ? null : item.getConfidence().doubleValue());
        payload.put("summary", truncate(item.getContent(), SUMMARY_MAX_LENGTH));
        payload.put("active", true);
        payload.put("projectionVersion", version);
        payload.put("updatedAt", timestamp(item.getUpdatedAt()));
        return new EventDraft("NODE", String.valueOf(item.getId()), version, "node.upsert",
                toJson(payload));
    }

    private EventDraft nodeDeleteDraft(Long nodeId, Long projectId) {
        long version = nextNodeVersion(nodeId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("mysqlId", String.valueOf(nodeId));
        payload.put("projectId", String.valueOf(projectId));
        payload.put("active", false);
        payload.put("projectionVersion", version);
        payload.put("updatedAt", LocalDateTime.now().toString());
        return new EventDraft("NODE", String.valueOf(nodeId), version, "node.delete",
                toJson(payload));
    }

    private EventDraft relationUpsertDraft(KnowledgeRelation relation) {
        long version = nextRelationVersion(relation.getId());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("relationId", String.valueOf(relation.getId()));
        payload.put("projectId", String.valueOf(relation.getProjectId()));
        payload.put("sourceId", String.valueOf(relation.getSourceKnowledgeId()));
        payload.put("targetId", String.valueOf(relation.getTargetKnowledgeId()));
        payload.put("relationType", relation.getRelationType());
        payload.put("label", relation.getLabel());
        payload.put("description", relation.getDescription());
        payload.put("confidence", relation.getConfidence() == null ? null : relation.getConfidence().doubleValue());
        payload.put("judgmentType", relation.getJudgmentType());
        payload.put("reviewStatus", relation.getReviewStatus());
        payload.put("paperId", relation.getPaperId() == null ? null : String.valueOf(relation.getPaperId()));
        payload.put("evidencePage", relation.getEvidencePage());
        payload.put("evidenceChunkId",
                relation.getEvidenceChunkId() == null ? null : String.valueOf(relation.getEvidenceChunkId()));
        payload.put("active", true);
        payload.put("projectionVersion", version);
        payload.put("updatedAt", timestamp(relation.getUpdatedAt()));
        return new EventDraft("RELATION", String.valueOf(relation.getId()), version, "relation.upsert",
                toJson(payload));
    }

    private EventDraft relationDeleteDraft(RelationDelete delete) {
        long version = nextRelationVersion(delete.relationId());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("relationId", String.valueOf(delete.relationId()));
        payload.put("projectId", String.valueOf(delete.projectId()));
        if (delete.sourceId() != null) {
            payload.put("sourceId", String.valueOf(delete.sourceId()));
        }
        if (delete.targetId() != null) {
            payload.put("targetId", String.valueOf(delete.targetId()));
        }
        payload.put("active", false);
        payload.put("projectionVersion", version);
        payload.put("updatedAt", LocalDateTime.now().toString());
        return new EventDraft("RELATION", String.valueOf(delete.relationId()), version, "relation.delete",
                toJson(payload));
    }

    private long nextNodeVersion(Long nodeId) {
        itemMapper.incrementProjectionVersion(nodeId);
        Long version = itemMapper.selectProjectionVersion(nodeId);
        return version == null ? 1L : version;
    }

    private long nextRelationVersion(Long relationId) {
        relationMapper.incrementProjectionVersion(relationId);
        Long version = relationMapper.selectProjectionVersion(relationId);
        return version == null ? 1L : version;
    }

    private String toJson(Map<String, Object> payload) {
        return com.researchos.common.util.JsonUtils.toJson(payload);
    }

    private boolean isActive(Long deleted) {
        return deleted == null || deleted == 0L;
    }

    private String timestamp(LocalDateTime value) {
        return (value == null ? LocalDateTime.now() : value).toString();
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private String compactUuid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private record NodeUpsert(KnowledgeItem item) {
    }

    private record RelationDelete(Long relationId, Long projectId, Long sourceId, Long targetId) {
    }

    private record EventDraft(String aggregateType, String aggregateId, long aggregateVersion,
                              String eventType, String payload) {
    }
}
