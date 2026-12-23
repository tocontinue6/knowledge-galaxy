package com.researchos.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.correction.AiCorrectionHistoryService;
import com.researchos.correction.dto.CorrectionHistoryResponse;
import com.researchos.graph.projection.GraphProjectionEventPublisher;
import com.researchos.knowledge.dto.BatchReviewRequest;
import com.researchos.knowledge.dto.BatchReviewResponse;
import com.researchos.knowledge.dto.KnowledgeCreateRequest;
import com.researchos.knowledge.dto.KnowledgeResponse;
import com.researchos.knowledge.dto.KnowledgeSourceInput;
import com.researchos.knowledge.dto.KnowledgeSourceResponse;
import com.researchos.knowledge.dto.KnowledgeUpdateRequest;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.Project;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.project.mapper.ProjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 知识库用例：CRUD、审核、来源。
 * AI 提取的知识一律 PENDING，只有审核通过（APPROVED）才进入检索范围。
 */
@Service
public class KnowledgeService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> REVIEW_STATUS = Set.of("PENDING", "APPROVED", "REJECTED");

    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeSourceMapper sourceMapper;
    private final ProjectMapper projectMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final ProjectAccessGuard accessGuard;
    private final AuditService auditService;
    private final AiCorrectionHistoryService correctionHistoryService;
    private final GraphProjectionEventPublisher eventPublisher;

    public KnowledgeService(KnowledgeItemMapper itemMapper, KnowledgeSourceMapper sourceMapper,
                            ProjectMapper projectMapper, ProjectPaperMapper projectPaperMapper,
                            PaperMapper paperMapper,
                            ProjectAccessGuard accessGuard, AuditService auditService,
                            AiCorrectionHistoryService correctionHistoryService,
                            GraphProjectionEventPublisher eventPublisher) {
        this.itemMapper = itemMapper;
        this.sourceMapper = sourceMapper;
        this.projectMapper = projectMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.accessGuard = accessGuard;
        this.auditService = auditService;
        this.correctionHistoryService = correctionHistoryService;
        this.eventPublisher = eventPublisher;
    }

    public PageResult<KnowledgeResponse> listByProject(Long projectId, Long userId, String roleCode,
                                                       String keyword, String knowledgeType,
                                                       String reviewStatus, int pageNum, int pageSize) {
        accessGuard.require(projectId, userId, roleCode);
        return page(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId), keyword, knowledgeType, reviewStatus,
                pageNum, pageSize);
    }

    /**
     * 全局知识：聚合当前用户所有项目的知识（ADMIN 不限项目）。
     */
    public PageResult<KnowledgeResponse> listGlobal(Long userId, String roleCode, Long projectId,
                                                    String keyword, String knowledgeType,
                                                    String reviewStatus, int pageNum, int pageSize) {
        LambdaQueryWrapper<KnowledgeItem> wrapper = new LambdaQueryWrapper<>();
        if (projectId != null) {
            accessGuard.require(projectId, userId, roleCode);
            wrapper.eq(KnowledgeItem::getProjectId, projectId);
        } else if (!"ADMIN".equals(roleCode)) {
            List<Long> projectIds = projectMapper.selectList(new LambdaQueryWrapper<Project>()
                            .eq(Project::getUserId, userId)
                            .eq(Project::getDeleted, 0L))
                    .stream().map(Project::getId).toList();
            if (projectIds.isEmpty()) {
                return PageResult.empty(Math.max(pageNum, 1), Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE));
            }
            wrapper.in(KnowledgeItem::getProjectId, projectIds);
        }
        return page(wrapper, keyword, knowledgeType, reviewStatus, pageNum, pageSize);
    }

    public KnowledgeResponse get(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem item = requireAccessible(knowledgeId, userId, roleCode);
        return toResponse(item, listSources(knowledgeId));
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse create(Long projectId, Long userId, String roleCode, KnowledgeCreateRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        String type = normalizeType(request.knowledgeType());

        KnowledgeItem item = new KnowledgeItem();
        item.setProjectId(projectId);
        item.setTitle(request.title().trim());
        item.setAlias(trimToNull(request.alias()));
        item.setContent(request.content().trim());
        item.setKnowledgeType(type);
        item.setResearchField(request.researchField());
        item.setSourceType("MANUAL");
        item.setReviewStatus("PENDING");
        item.setTags(request.tags() == null ? null : JsonUtils.toJson(request.tags()));
        item.setCreatedBy(userId);
        item.setUpdatedBy(userId);
        itemMapper.insert(item);

        // 人工提供的来源证据视为用户已确认，直接 APPROVED；AI 生成的证据必须单独审核
        insertSources(item.getId(), projectId, request.sources(), userId, "APPROVED");
        eventPublisher.publishNodeUpsert(item);
        return toResponse(itemMapper.selectById(item.getId()), listSources(item.getId()));
    }

    /**
     * 供对话助手保存回答/笔记使用：默认进入待审核，来源证据由调用方校验后传入。
     */
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse createDraft(Long projectId, Long userId, String roleCode, String title,
                                         String content, String knowledgeType, String sourceType,
                                         List<KnowledgeSourceInput> sources) {
        accessGuard.require(projectId, userId, roleCode);
        if (title == null || title.isBlank() || content == null || content.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "知识标题与内容不能为空");
        }
        String safeTitle = title.trim();
        KnowledgeItem item = new KnowledgeItem();
        item.setProjectId(projectId);
        item.setTitle(safeTitle.length() > 255 ? safeTitle.substring(0, 255) : safeTitle);
        item.setContent(content.trim());
        item.setKnowledgeType(normalizeType(knowledgeType));
        item.setSourceType(sourceType == null ? "ASSISTANT" : sourceType);
        item.setReviewStatus("PENDING");
        item.setCreatedBy(userId);
        item.setUpdatedBy(userId);
        itemMapper.insert(item);
        insertSources(item.getId(), projectId, sources, userId, "PENDING");
        eventPublisher.publishNodeUpsert(item);
        return toResponse(itemMapper.selectById(item.getId()), listSources(item.getId()));
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse update(Long knowledgeId, Long userId, String roleCode, KnowledgeUpdateRequest request) {
        KnowledgeItem before = requireAccessible(knowledgeId, userId, roleCode);
        KnowledgeItem patch = new KnowledgeItem();
        patch.setId(knowledgeId);
        patch.setTitle(request.title().trim());
        patch.setAlias(trimToNull(request.alias()));
        patch.setContent(request.content().trim());
        patch.setKnowledgeType(normalizeType(request.knowledgeType()));
        patch.setResearchField(request.researchField());
        patch.setTags(request.tags() == null ? null : JsonUtils.toJson(request.tags()));
        String note = trimToNull(request.correctionNote());
        String historyNote = note == null ? "手动纠错" : truncate(note, 500);
        patch.setCorrectedFlag(1);
        patch.setCorrectedBy(userId);
        patch.setCorrectedAt(LocalDateTime.now());
        patch.setCorrectionNote(historyNote);
        patch.setUpdatedBy(userId);
        itemMapper.updateById(patch);
        KnowledgeItem after = itemMapper.selectById(knowledgeId);
        correctionHistoryService.record(AiCorrectionHistoryService.RESOURCE_KNOWLEDGE,
                knowledgeId, after.getProjectId(), snapshot(before), snapshot(after), historyNote,
                userId);
        auditService.record(userId, "KNOWLEDGE_CORRECT", "KNOWLEDGE", knowledgeId,
                Map.of("note", historyNote));
        eventPublisher.publishNodeUpsert(after);
        return toResponse(after, listSources(knowledgeId));
    }

    public List<CorrectionHistoryResponse> correctionHistory(Long knowledgeId, Long userId,
                                                             String roleCode) {
        requireAccessible(knowledgeId, userId, roleCode);
        return correctionHistoryService.list(AiCorrectionHistoryService.RESOURCE_KNOWLEDGE,
                knowledgeId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem item = requireAccessible(knowledgeId, userId, roleCode);
        KnowledgeItem patch = new KnowledgeItem();
        patch.setId(knowledgeId);
        patch.setDeleted(knowledgeId);
        patch.setUpdatedBy(userId);
        itemMapper.updateById(patch);
        sourceMapper.update(null, new LambdaUpdateWrapper<KnowledgeSource>()
                .eq(KnowledgeSource::getKnowledgeId, knowledgeId)
                .eq(KnowledgeSource::getDeleted, 0L)
                .set(KnowledgeSource::getDeleted, knowledgeId));
        eventPublisher.publishNodeDelete(item.getProjectId(), knowledgeId);
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse approve(Long knowledgeId, Long userId, String roleCode, String note) {
        return review(knowledgeId, userId, roleCode, "APPROVED", note);
    }

    /**
     * 批量审核：只处理当前项目中处于 PENDING 的知识，其余计入 skipped。
     * 驳回必须填写统一原因；审核结果一次性写审计，避免逐条刷日志。
     */
    @Transactional(rollbackFor = Exception.class)
    public BatchReviewResponse batchReview(Long projectId, Long userId, String roleCode,
                                           BatchReviewRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        String action = request.action() == null ? "" : request.action().trim().toUpperCase();
        if (!Set.of("APPROVE", "REJECT").contains(action)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的审核动作：" + request.action());
        }
        String note = trimToNull(request.note());
        if ("REJECT".equals(action) && note == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "批量驳回必须填写原因");
        }
        List<Long> ids = request.ids().stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择要审核的知识");
        }
        List<KnowledgeItem> items = itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .in(KnowledgeItem::getId, ids));
        String status = "APPROVE".equals(action) ? "APPROVED" : "REJECTED";
        int reviewed = 0;
        List<KnowledgeItem> reviewedItems = new java.util.ArrayList<>();
        for (KnowledgeItem item : items) {
            if (!"PENDING".equals(item.getReviewStatus())) {
                continue;
            }
            KnowledgeItem patch = new KnowledgeItem();
            patch.setId(item.getId());
            patch.setReviewStatus(status);
            patch.setReviewedBy(userId);
            patch.setReviewedAt(LocalDateTime.now());
            patch.setReviewNote(note);
            patch.setUpdatedBy(userId);
            itemMapper.updateById(patch);
            reviewedItems.add(itemMapper.selectById(item.getId()));
            reviewed++;
        }
        GraphProjectionEventPublisher.Batch batch = eventPublisher.batch(projectId);
        reviewedItems.forEach(batch::nodeUpsert);
        batch.commit();
        int skipped = ids.size() - reviewed;
        auditService.record(userId, "KNOWLEDGE_BATCH_" + action, "PROJECT", projectId,
                Map.of("reviewed", reviewed, "skipped", skipped));
        return new BatchReviewResponse(reviewed, skipped);
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse reject(Long knowledgeId, Long userId, String roleCode, String note) {
        if (note == null || note.isBlank()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "驳回必须填写原因");
        }
        return review(knowledgeId, userId, roleCode, "REJECTED", note);
    }

    public List<KnowledgeSourceResponse> sources(Long knowledgeId, Long userId, String roleCode) {
        requireAccessible(knowledgeId, userId, roleCode);
        return listSources(knowledgeId);
    }

    private KnowledgeResponse review(Long knowledgeId, Long userId, String roleCode,
                                     String status, String note) {
        requireAccessible(knowledgeId, userId, roleCode);
        KnowledgeItem patch = new KnowledgeItem();
        patch.setId(knowledgeId);
        patch.setReviewStatus(status);
        patch.setReviewedBy(userId);
        patch.setReviewedAt(LocalDateTime.now());
        patch.setReviewNote(note);
        patch.setUpdatedBy(userId);
        itemMapper.updateById(patch);
        auditService.record(userId, "KNOWLEDGE_" + status, "KNOWLEDGE", knowledgeId,
                Map.of("note", note == null ? "" : note));
        KnowledgeItem after = itemMapper.selectById(knowledgeId);
        eventPublisher.publishNodeUpsert(after);
        return toResponse(after, listSources(knowledgeId));
    }

    private PageResult<KnowledgeResponse> page(LambdaQueryWrapper<KnowledgeItem> wrapper, String keyword,
                                               String knowledgeType, String reviewStatus,
                                               int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        wrapper.eq(KnowledgeItem::getDeleted, 0L)
                .eq(knowledgeType != null && !knowledgeType.isBlank(), KnowledgeItem::getKnowledgeType, knowledgeType)
                .eq(reviewStatus != null && !reviewStatus.isBlank(), KnowledgeItem::getReviewStatus, reviewStatus)
                .orderByDesc(KnowledgeItem::getId);
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            wrapper.and(w -> w.like(KnowledgeItem::getTitle, trimmed).or().like(KnowledgeItem::getContent, trimmed));
        }
        Page<KnowledgeItem> page = itemMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        Map<Long, String> sourcePaperTitles = loadSourcePaperTitles(page.getRecords());
        List<KnowledgeResponse> records = page.getRecords().stream()
                .map(item -> toResponse(item, List.of(), sourcePaperTitles.get(item.getId()))).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    /** 列表页批量查询每条知识首条来源证据对应的论文标题，避免逐条查询 */
    private Map<Long, String> loadSourcePaperTitles(List<KnowledgeItem> items) {
        if (items == null || items.isEmpty()) {
            return Map.of();
        }
        List<Long> knowledgeIds = items.stream().map(KnowledgeItem::getId).toList();
        List<KnowledgeSource> sources = sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                .in(KnowledgeSource::getKnowledgeId, knowledgeIds)
                .eq(KnowledgeSource::getDeleted, 0L)
                .orderByAsc(KnowledgeSource::getId));
        Map<Long, Long> knowledgeToPaper = new LinkedHashMap<>();
        java.util.Set<Long> paperIds = new java.util.LinkedHashSet<>();
        for (KnowledgeSource source : sources) {
            if (source.getPaperId() == null) {
                continue;
            }
            knowledgeToPaper.putIfAbsent(source.getKnowledgeId(), source.getPaperId());
            paperIds.add(source.getPaperId());
        }
        if (paperIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> paperTitles = new java.util.HashMap<>();
        paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                        .in(Paper::getId, paperIds)
                        .eq(Paper::getDeleted, 0L))
                .forEach(paper -> paperTitles.put(paper.getId(), paper.getTitle()));
        Map<Long, String> result = new java.util.HashMap<>();
        knowledgeToPaper.forEach((knowledgeId, paperId) -> {
            String title = paperTitles.get(paperId);
            if (title != null) {
                result.put(knowledgeId, title);
            }
        });
        return result;
    }

    private void insertSources(Long knowledgeId, Long projectId, List<KnowledgeSourceInput> inputs,
                               Long userId, String reviewStatus) {
        if (inputs == null || inputs.isEmpty()) {
            return;
        }
        for (KnowledgeSourceInput input : inputs) {
            if (input.paperId() == null) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "来源必须指定文献");
            }
            assertPaperInProject(input.paperId(), projectId);
            KnowledgeSource source = new KnowledgeSource();
            source.setKnowledgeId(knowledgeId);
            source.setPaperId(input.paperId());
            source.setChunkId(input.chunkId());
            source.setPageNumber(input.pageNumber());
            source.setSection(trimToNull(input.section()));
            source.setMentionType(trimToNull(input.mentionType()));
            source.setEvidenceText(input.evidenceText());
            source.setReviewStatus(reviewStatus);
            sourceMapper.insert(source);
        }
    }

    private void assertPaperInProject(Long paperId, Long projectId) {
        Long count = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (count == null || count == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "来源文献不属于当前项目");
        }
    }

    private KnowledgeItem requireAccessible(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem item = itemMapper.selectById(knowledgeId);
        if (item == null || (item.getDeleted() != null && item.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识条目不存在或已删除");
        }
        accessGuard.require(item.getProjectId(), userId, roleCode);
        return item;
    }

    private List<KnowledgeSourceResponse> listSources(Long knowledgeId) {
        return sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .eq(KnowledgeSource::getKnowledgeId, knowledgeId)
                        .eq(KnowledgeSource::getDeleted, 0L)
                        .orderByAsc(KnowledgeSource::getId))
                .stream()
                .map(KnowledgeSourceResponse::from)
                .toList();
    }

    private String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return KnowledgeTypes.DEFAULT_NODE;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        if (!KnowledgeTypes.isValid(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的知识类型：" + type);
        }
        return upper;
    }

    private KnowledgeResponse toResponse(KnowledgeItem item, List<KnowledgeSourceResponse> sources) {
        return toResponse(item, sources, null);
    }

    private KnowledgeResponse toResponse(KnowledgeItem item, List<KnowledgeSourceResponse> sources,
                                         String sourcePaperTitle) {
        return new KnowledgeResponse(item.getId(), item.getProjectId(), item.getTitle(), item.getAlias(),
                item.getContent(),
                item.getKnowledgeType(), item.getResearchField(), item.getSourceType(), item.getReviewStatus(),
                item.getConfidence(), toList(item.getTags()), item.getDedupStatus(), item.getDuplicateOfId(),
                item.getReviewedBy(), item.getReviewedAt(),
                item.getReviewNote(), item.getCorrectedFlag() != null && item.getCorrectedFlag() == 1,
                item.getCorrectedBy(), item.getCorrectedAt(), item.getCorrectionNote(),
                item.getCreatedAt(), item.getUpdatedAt(), sources, sourcePaperTitle);
    }

    /** 纠错历史只记录可被人工修改的语义字段 */
    private Map<String, Object> snapshot(KnowledgeItem item) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("title", item.getTitle());
        snapshot.put("alias", item.getAlias());
        snapshot.put("content", item.getContent());
        snapshot.put("knowledgeType", item.getKnowledgeType());
        snapshot.put("researchField", item.getResearchField());
        snapshot.put("tags", toList(item.getTags()));
        snapshot.put("reviewStatus", item.getReviewStatus());
        return snapshot;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int max) {
        return value.length() > max ? value.substring(0, max) : value;
    }

    private List<String> toList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }
}
