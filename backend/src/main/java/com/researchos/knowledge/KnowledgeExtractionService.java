package com.researchos.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.projection.GraphProjectionEventPublisher;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.PaperService;
import com.researchos.literature.analysis.LiteratureAnalysisService;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.PromptTemplates;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 候选知识抽取：模型输出多条知识，全部以 PENDING 落库，等待人工审核。
 * 审核通过前不会进入检索范围（L3 -> L4 的边界由 review_status 控制）。
 */
@Service
public class KnowledgeExtractionService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeExtractionService.class);
    private static final int CONTEXT_CHARS = 12000;
    private static final int MAX_ITEMS = 20;
    private static final BigDecimal MIN_CONFIDENCE = BigDecimal.valueOf(0.6);

    private final ProjectAccessGuard accessGuard;
    private final PaperService paperService;
    private final PaperMapper paperMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeSourceMapper sourceMapper;
    private final LiteratureAnalysisService analysisService;
    private final PromptTemplates promptTemplates;
    private final TaskService taskService;
    private final EffectiveModelResolver modelResolver;
    private final GraphProjectionEventPublisher eventPublisher;

    public KnowledgeExtractionService(ProjectAccessGuard accessGuard, PaperService paperService,
                                      PaperMapper paperMapper, ProjectPaperMapper projectPaperMapper,
                                      KnowledgeItemMapper itemMapper, KnowledgeSourceMapper sourceMapper,
                                      LiteratureAnalysisService analysisService,
                                      PromptTemplates promptTemplates, TaskService taskService,
                                      EffectiveModelResolver modelResolver,
                                      GraphProjectionEventPublisher eventPublisher) {
        this.accessGuard = accessGuard;
        this.paperService = paperService;
        this.paperMapper = paperMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.itemMapper = itemMapper;
        this.sourceMapper = sourceMapper;
        this.analysisService = analysisService;
        this.promptTemplates = promptTemplates;
        this.taskService = taskService;
        this.modelResolver = modelResolver;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 发起抽取任务。项目必须归属当前用户，文献必须已解析并属于该项目。
     */
    public TaskRecord requestExtraction(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "文献尚未解析完成，暂不能抽取知识");
        }
        Long linked = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (linked == null || linked == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该文献不属于当前项目");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        TaskRecord task = taskService.createKnowledgeTask(projectId, userId, paperId, modelProfileId);
        updatePaperKnowledgeStatus(paperId, "PROCESSING", null, userId);
        return task;
    }

    /**
     * 解析完成或关联已解析论文后自动触发知识抽取；失败只记日志，不影响解析/关联主流程。
     */
    public void triggerAutoExtraction(Long projectId, Long paperId, Long userId) {
        if (projectId == null || paperId == null || userId == null) {
            return;
        }
        try {
            Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
            TaskRecord task = taskService.createKnowledgeTask(projectId, userId, paperId, modelProfileId);
            updatePaperKnowledgeStatus(paperId, "PROCESSING", null, userId);
            log.info("自动触发知识抽取 taskId={} projectId={} paperId={}",
                    task.getId(), projectId, paperId);
        } catch (RuntimeException ex) {
            log.warn("自动触发知识抽取失败 projectId={} paperId={}: {}",
                    projectId, paperId, ex.getMessage());
        }
    }

    private void updatePaperKnowledgeStatus(Long paperId, String status, java.time.LocalDateTime extractedAt,
                                            Long userId) {
        Paper patch = new Paper();
        patch.setId(paperId);
        patch.setKnowledgeStatus(status);
        if (extractedAt != null) {
            patch.setKnowledgeExtractedAt(extractedAt);
        }
        if (userId != null) {
            patch.setUpdatedBy(userId);
        }
        paperMapper.updateById(patch);
    }

    /**
     * 抽取结果：本次可参与图谱草稿的节点 ID。复用时 createdCount 为 0。
     */
    public record ExtractionResult(List<Long> knowledgeIds, int createdCount) {
    }

    /**
     * 任务执行入口，返回写入的候选知识条数。
     */
    public int extractForTask(Long projectId, Long paperId, Long userId) {
        return extractForTask(projectId, paperId, userId, null);
    }

    public int extractForTask(Long projectId, Long paperId, Long userId, Long modelProfileId) {
        return extractForTaskResult(projectId, paperId, userId, modelProfileId).createdCount();
    }

    /**
     * 抽取候选知识并返回节点 ID，供图谱草稿链路继续去重与关系生成。
     */
    @Transactional(rollbackFor = Exception.class)
    public ExtractionResult extractForTaskResult(Long projectId, Long paperId, Long userId,
                                                 Long modelProfileId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, modelProfileId);
        log.info("知识抽取使用模型 paperId={} profileId={} modelName={} billSource={}",
                paperId, model.profileId(), model.modelName(), model.billSource());
        String context = analysisService.contextForPaper(paperId, CONTEXT_CHARS);
        String userPrompt = "论文ID：" + paperId + "\n"
                + "标题：" + safe(paper.getTitle()) + "\n"
                + "摘要：" + safe(paper.getAbstractText()) + "\n"
                + "正文（含物理页标记）：\n" + context;

        String raw = model.client().complete(promptTemplates.knowledge(), userPrompt);
        List<Map<String, Object>> items = parseItems(raw);
        if (items.isEmpty()) {
            raw = model.client().complete(promptTemplates.knowledge(), userPrompt);
            items = parseItems(raw);
        }
        if (items.isEmpty()) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型未返回可用的知识条目");
        }

        int created = 0;
        List<Long> createdIds = new ArrayList<>();
        List<KnowledgeItem> createdItems = new ArrayList<>();
        Set<String> seenTitles = new HashSet<>();
        for (Map<String, Object> node : items) {
            String title = stringValue(node.get("title"));
            String content = stringValue(node.get("content"));
            if (title == null || content == null || !seenTitles.add(title)) {
                continue;
            }
            BigDecimal confidence = toConfidence(node.get("confidence"));
            // 提示词要求低于 0.6 的知识不输出，这里是入库前的兜底过滤
            if (confidence != null && confidence.compareTo(MIN_CONFIDENCE) < 0) {
                continue;
            }
            KnowledgeItem item = new KnowledgeItem();
            item.setProjectId(projectId);
            item.setTitle(truncate(title, 255));
            item.setContent(content);
            item.setKnowledgeType(KnowledgeTypes.normalizeExtraction(stringValue(node.get("knowledgeType"))));
            item.setSourceType("AI_EXTRACTED");
            item.setReviewStatus("PENDING");
            item.setConfidence(confidence);
            item.setDedupKey(KnowledgeDedup.key(title));
            List<String> keywords = stringList(node.get("keywords"));
            if (!keywords.isEmpty()) {
                item.setTags(JsonUtils.toJson(keywords));
            }
            item.setCreatedBy(userId);
            item.setUpdatedBy(userId);
            itemMapper.insert(item);

            insertSources(item.getId(), paperId, node.get("sources"),
                    stringValue(node.get("evidenceType")), confidence);
            createdIds.add(item.getId());
            createdItems.add(item);
            created++;
        }
        GraphProjectionEventPublisher.Batch batch = eventPublisher.batch(projectId);
        createdItems.forEach(batch::nodeUpsert);
        batch.commit();
        log.info("候选知识抽取完成 paperId={} created={}", paperId, created);
        return new ExtractionResult(createdIds, created);
    }

    /**
     * 当前项目中已由该论文贡献的知识节点（排除已驳回与已删除），
     * 用于同一论文重复发起图谱草稿时复用节点、避免重复调用模型。
     */
    public List<Long> existingKnowledgeIds(Long projectId, Long paperId) {
        List<Long> knowledgeIds = sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .eq(KnowledgeSource::getPaperId, paperId)
                        .eq(KnowledgeSource::getDeleted, 0L))
                .stream()
                .map(KnowledgeSource::getKnowledgeId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (knowledgeIds.isEmpty()) {
            return List.of();
        }
        return itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                        .eq(KnowledgeItem::getProjectId, projectId)
                        .eq(KnowledgeItem::getDeleted, 0L)
                        .ne(KnowledgeItem::getReviewStatus, "REJECTED")
                        .in(KnowledgeItem::getId, knowledgeIds)
                        .orderByAsc(KnowledgeItem::getId))
                .stream().map(KnowledgeItem::getId).toList();
    }

    private void insertSources(Long knowledgeId, Long paperId, Object sourcesNode,
                               String evidenceType, BigDecimal confidence) {
        if (!(sourcesNode instanceof List<?> list)) {
            return;
        }
        String normalizedEvidenceType = KnowledgeEvidenceTypes.normalizeEvidence(evidenceType);
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> source)) {
                continue;
            }
            KnowledgeSource entity = new KnowledgeSource();
            entity.setKnowledgeId(knowledgeId);
            entity.setPaperId(paperId);
            entity.setPageNumber(toInteger(source.get("pageNumber")));
            entity.setSection(truncate(stringValue(source.get("section")), 255));
            entity.setEvidenceType(normalizedEvidenceType);
            entity.setEvidenceText(truncate(stringValue(source.get("evidenceText")), 2000));
            entity.setConfidence(confidence);
            // AI 抽取的证据默认待审核；节点审核通过不代表证据自动通过
            entity.setReviewStatus("PENDING");
            sourceMapper.insert(entity);
        }
    }

    private List<Map<String, Object>> parseItems(String raw) {
        if (raw == null) {
            return List.of();
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return List.of();
        }
        Map<?, ?> parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        if (parsed == null || !(parsed.get("items") instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(node -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> typed = (Map<String, Object>) node;
                    return typed;
                })
                .limit(MAX_ITEMS)
                .toList();
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object element : list) {
            String text = stringValue(element);
            if (text != null && result.size() < 8) {
                result.add(text);
            }
        }
        return result;
    }

    private BigDecimal toConfidence(Object value) {
        if (value instanceof Number number) {
            double raw = Math.max(0d, Math.min(1d, number.doubleValue()));
            return BigDecimal.valueOf(raw).setScale(3, java.math.RoundingMode.HALF_UP);
        }
        return null;
    }

    private Integer toInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return null;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
