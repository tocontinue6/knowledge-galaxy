package com.researchos.graph.projection;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.graph.KnowledgeGraphProperties;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.graph.neo4j.Neo4jGraphWriter;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 图谱投影全量回填：按项目分批写入 Neo4j，断点进度落库，完成后进入 CATCHING_UP 等待追平与对账。
 *
 * <p>回填直接写 Neo4j，不生成 Outbox 事件；回填期间业务写入照常进入 Outbox，
 * 由版本保护保证旧快照不会覆盖新事件。</p>
 */
@Service
public class GraphBackfillService {

    private static final Logger log = LoggerFactory.getLogger(GraphBackfillService.class);

    private final KnowledgeGraphProperties properties;
    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final Neo4jGraphWriter writer;
    private final GraphProjectionService projectionService;
    private final TaskService taskService;

    public GraphBackfillService(KnowledgeGraphProperties properties,
                                KnowledgeItemMapper itemMapper,
                                KnowledgeRelationMapper relationMapper,
                                Neo4jGraphWriter writer,
                                GraphProjectionService projectionService,
                                TaskService taskService) {
        this.properties = properties;
        this.itemMapper = itemMapper;
        this.relationMapper = relationMapper;
        this.writer = writer;
        this.projectionService = projectionService;
        this.taskService = taskService;
    }

    public void execute(TaskRecord task) {
        Long projectId = task.getProjectId() != null ? task.getProjectId() : task.getBusinessId();
        if (projectId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "回填任务缺少项目 ID");
        }
        GraphProjection row = projectionService.findRow(projectId);
        if (row == null) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "项目缺少图谱投影状态记录");
        }
        try {
            if (GraphProjectionStatus.REBUILDING.name().equals(row.getStatus())) {
                writer.clearProject(projectId);
                projectionService.markStatus(projectId, GraphProjectionStatus.BACKFILLING);
                taskService.updateStage(task.getId(), "REBUILDING", 5);
            }
            List<KnowledgeItem> items = itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                    .eq(KnowledgeItem::getProjectId, projectId)
                    .eq(KnowledgeItem::getDeleted, 0L)
                    .orderByAsc(KnowledgeItem::getId));
            Set<Long> activeNodeIds = new HashSet<>();
            items.forEach(item -> activeNodeIds.add(item.getId()));
            List<KnowledgeRelation> relations = relationMapper.selectList(
                            new LambdaQueryWrapper<KnowledgeRelation>()
                                    .eq(KnowledgeRelation::getProjectId, projectId)
                                    .eq(KnowledgeRelation::getDeleted, 0L)
                                    .eq(KnowledgeRelation::getReviewStatus, "APPROVED")
                                    .orderByAsc(KnowledgeRelation::getId))
                    .stream()
                    .filter(relation -> activeNodeIds.contains(relation.getSourceKnowledgeId())
                            && activeNodeIds.contains(relation.getTargetKnowledgeId()))
                    .toList();

            int totalNodes = items.size();
            int totalRelations = relations.size();
            projectionService.updateBackfillProgress(projectId, totalNodes, 0, totalRelations, 0);
            taskService.updateStage(task.getId(), "BACKFILLING_NODES", 10);
            taskService.updateProgress(task.getId(), 10);

            int batchSize = Math.max(properties.getProjection().getBatchSize(), 1);
            int processedNodes = 0;
            for (int start = 0; start < totalNodes; start += batchSize) {
                List<KnowledgeItem> batch = items.subList(start, Math.min(start + batchSize, totalNodes));
                writer.applyNodeSnapshots(projectId, batch);
                processedNodes += batch.size();
                projectionService.updateBackfillProgress(projectId, totalNodes, processedNodes,
                        totalRelations, 0);
                int progress = 10 + (int) (60.0 * processedNodes / Math.max(totalNodes, 1));
                taskService.updateProgress(task.getId(), progress);
            }

            taskService.updateStage(task.getId(), "BACKFILLING_RELATIONS", 70);
            int processedRelations = 0;
            for (int start = 0; start < totalRelations; start += batchSize) {
                List<KnowledgeRelation> batch = relations.subList(start,
                        Math.min(start + batchSize, totalRelations));
                writer.applyRelationSnapshots(projectId, batch);
                processedRelations += batch.size();
                projectionService.updateBackfillProgress(projectId, totalNodes, processedNodes,
                        totalRelations, processedRelations);
                int progress = 70 + (int) (20.0 * processedRelations / Math.max(totalRelations, 1));
                taskService.updateProgress(task.getId(), progress);
            }

            projectionService.updateBackfillProgress(projectId, totalNodes, processedNodes,
                    totalRelations, processedRelations);
            projectionService.markCatchingUp(projectId);
            taskService.updateStage(task.getId(), "CATCHING_UP", 90);
            taskService.updateProgress(task.getId(), 90);
            log.info("图谱投影回填完成，进入追平阶段 projectId={} nodes={} relations={}",
                    projectId, totalNodes, totalRelations);
        } catch (RuntimeException ex) {
            projectionService.markBackfillFailed(projectId, ex.getMessage());
            throw ex;
        }
    }
}
