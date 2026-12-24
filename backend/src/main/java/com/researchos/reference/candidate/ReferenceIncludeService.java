package com.researchos.reference.candidate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.extraction.BasicExtractionService;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.download.ReferenceDownloadService;
import com.researchos.reference.download.ReferenceDownloadService.DownloadOutcome;
import com.researchos.reference.dto.ReferenceIncludeBatchResponse;
import com.researchos.reference.dto.ReferenceIncludeItemResponse;
import com.researchos.reference.dto.ReferenceIncludeRequest;
import com.researchos.reference.dto.ReferencePaperResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 用户勾选确认纳入（第 1 步）：
 * 1. 支持将向前追溯参考文献与向后追踪被引文献纳入项目正式文献集合；
 * 2. 项目内去重：优先按 DOI、其次按标准化标题匹配已有项目论文，命中则复用现有记录，不重复下载与解析；
 * 3. 未命中时复用现有引用论文下载/解析链路（下载成功后自动创建解析任务），并记录来源方向（biz_file.source）；
 * 4. 纳入后自动触发基础研究信息提取（复用现有结构化摘要 SUMMARY 任务，论文解析完成后执行）；
 * 5. 未勾选的候选不会被纳入项目文献。
 */
@Service
public class ReferenceIncludeService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceIncludeService.class);
    private static final int MAX_INCLUDE_BATCH = 50;
    private static final int MAX_ERROR_CHARS = 1000;

    private final PaperService paperService;
    private final ReferencePaperMapper referencePaperMapper;
    private final ReferenceDownloadService referenceDownloadService;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final BasicExtractionService basicExtractionService;
    private final AuditService auditService;

    public ReferenceIncludeService(PaperService paperService, ReferencePaperMapper referencePaperMapper,
                                   ReferenceDownloadService referenceDownloadService,
                                   ProjectPaperMapper projectPaperMapper, PaperMapper paperMapper,
                                   BasicExtractionService basicExtractionService, AuditService auditService) {
        this.paperService = paperService;
        this.referencePaperMapper = referencePaperMapper;
        this.referenceDownloadService = referenceDownloadService;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.basicExtractionService = basicExtractionService;
        this.auditService = auditService;
    }

    public ReferenceIncludeBatchResponse includeBatch(Long projectId, Long corePaperId,
                                                      ReferenceIncludeRequest request,
                                                      Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        List<Long> ids = normalizeSelection(request == null ? null : request.referenceIds());
        List<ReferencePaper> targets = loadValidatedTargets(projectId, corePaperId, ids);
        Map<String, Paper> projectByDoi = new LinkedHashMap<>();
        Map<String, Paper> projectByTitle = new LinkedHashMap<>();
        loadProjectPaperIndex(projectId, projectByDoi, projectByTitle);

        List<ReferenceIncludeItemResponse> items = new ArrayList<>();
        for (ReferencePaper reference : targets) {
            items.add(includeOne(projectId, corePaperId, reference, projectByDoi, projectByTitle, userId, roleCode));
        }

        int included = 0;
        int reused = 0;
        int pending = 0;
        int failed = 0;
        for (ReferenceIncludeItemResponse item : items) {
            switch (item.status()) {
                case "INCLUDED", "ALREADY_INCLUDED" -> included++;
                case "DUPLICATE_REUSED" -> {
                    included++;
                    reused++;
                }
                case "DOWNLOADING" -> {
                    included++;
                    pending++;
                }
                default -> failed++;
            }
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("corePaperId", corePaperId);
        detail.put("total", items.size());
        detail.put("includedCount", included);
        detail.put("reusedCount", reused);
        detail.put("pendingCount", pending);
        detail.put("failedCount", failed);
        auditService.record(userId, "REFERENCE_INCLUDE", "PAPER", corePaperId, detail);
        log.info("候选论文确认纳入完成 projectId={} corePaperId={} total={} included={} reused={} pending={} failed={}",
                projectId, corePaperId, items.size(), included, reused, pending, failed);
        return new ReferenceIncludeBatchResponse(projectId, corePaperId, items.size(), included,
                reused, pending, failed, items);
    }

    /**
     * 解析任务完成后回调：若该文件来源于已确认纳入的候选论文，则回填纳入论文 ID 并自动触发基础信息提取。
     */
    public void onParsedFile(Long projectId, Paper paper, Long fileId, Long userId) {
        if (projectId == null || paper == null || paper.getId() == null || fileId == null) {
            return;
        }
        List<ReferencePaper> rows = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getFileId, fileId)
                .eq(ReferencePaper::getIncludedStatus, CandidateRules.INCLUDED_YES)
                .eq(ReferencePaper::getDeleted, 0L));
        if (rows == null || rows.isEmpty()) {
            return;
        }
        for (ReferencePaper row : rows) {
            if (Objects.equals(row.getIncludedPaperId(), paper.getId())) {
                continue;
            }
            referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                    .eq("id", row.getId())
                    .eq("project_id", projectId)
                    .set("included_paper_id", paper.getId())
                    .set("updated_at", LocalDateTime.now())
                    .set("updated_by", userId));
        }
        ensureBasicExtraction(projectId, paper, userId);
    }

    // ------------------------------------------------------------------ 单个候选纳入

    private ReferenceIncludeItemResponse includeOne(Long projectId, Long corePaperId, ReferencePaper reference,
                                                    Map<String, Paper> projectByDoi, Map<String, Paper> projectByTitle,
                                                    Long userId, String roleCode) {
        String title = reference.getTitle();
        if (CandidateRules.INCLUDED_YES.equals(reference.getIncludedStatus())
                && reference.getIncludedPaperId() != null) {
            Paper existingIncluded = findActivePaper(reference.getIncludedPaperId());
            if (existingIncluded != null) {
                if (reference.getBasicExtractionStatus() == null
                        || "PENDING".equals(reference.getBasicExtractionStatus())
                        || "PARSE_FAILED".equals(reference.getBasicExtractionStatus())
                        || "FAILED".equals(reference.getBasicExtractionStatus())) {
                    ensureBasicExtraction(projectId, existingIncluded, userId);
                }
                return new ReferenceIncludeItemResponse(reference.getId(), title, "ALREADY_INCLUDED",
                        existingIncluded.getId(), reference.getFileId(), reference.getDownloadStatus(),
                        "该论文已纳入项目文献");
            }
        }
        // 项目内去重：DOI 优先，其次标准化标题；命中则复用现有论文，不重复下载与解析
        Paper duplicate = findProjectDuplicate(reference, projectByDoi, projectByTitle);
        if (duplicate != null) {
            markIncluded(projectId, reference.getId(), duplicate.getId(), userId);
            updateReferenceExtractionStatus(projectId, reference.getId(), "PENDING", null, null);
            ensureBasicExtraction(projectId, duplicate, userId);
            return new ReferenceIncludeItemResponse(reference.getId(), title, "DUPLICATE_REUSED",
                    duplicate.getId(), duplicate.getFileId(), reference.getDownloadStatus(),
                    "项目内已存在同一论文，已复用现有记录并触发基础信息提取");
        }

        if (!ReferenceDownloadService.isDownloadable(reference)) {
            String reason = "该候选尚未完成可靠匹配，不能纳入项目文献";
            updateReferenceExtractionStatus(projectId, reference.getId(), "FAILED", reason, null);
            return new ReferenceIncludeItemResponse(reference.getId(), title, "FAILED", null,
                    reference.getFileId(), reference.getDownloadStatus(), reason);
        }
        try {
            DownloadOutcome outcome = referenceDownloadService.downloadWithOutcome(
                    projectId, corePaperId, reference.getId(), userId, roleCode);
            ReferencePaperResponse response = outcome.reference();
            String downloadStatus = response.downloadStatus();
            if (ReferenceDownloadService.SUCCESS_STATUSES.contains(downloadStatus) && response.fileId() != null) {
                Paper parsed = findPaperByFileId(response.fileId());
                if (parsed != null) {
                    markIncluded(projectId, reference.getId(), parsed.getId(), userId);
                    updateReferenceExtractionStatus(projectId, reference.getId(), "PENDING", null, null);
                    ensureBasicExtraction(projectId, parsed, userId);
                    return new ReferenceIncludeItemResponse(reference.getId(), title, "INCLUDED",
                            parsed.getId(), response.fileId(), downloadStatus,
                            "已纳入项目文献并触发基础信息提取");
                }
                markIncluded(projectId, reference.getId(), null, userId);
                updateReferenceExtractionStatus(projectId, reference.getId(), "PENDING", null, null);
                return new ReferenceIncludeItemResponse(reference.getId(), title, "DOWNLOADING", null,
                        response.fileId(), downloadStatus,
                        "已获取全文，等待后台解析完成后自动纳入并提取基础研究信息");
            }
            String reason = response.failureReason() == null || response.failureReason().isBlank()
                    ? "获取全文失败" : response.failureReason();
            updateReferenceExtractionStatus(projectId, reference.getId(), "DOWNLOAD_FAILED", reason, null);
            return new ReferenceIncludeItemResponse(reference.getId(), title, "DOWNLOAD_FAILED", null,
                    null, downloadStatus, reason);
        } catch (BusinessException ex) {
            String message = ex.getMessage() == null ? "纳入失败" : ex.getMessage();
            updateReferenceExtractionStatus(projectId, reference.getId(), "FAILED", message, null);
            return new ReferenceIncludeItemResponse(reference.getId(), title, "FAILED", null,
                    reference.getFileId(), reference.getDownloadStatus(), message);
        } catch (RuntimeException ex) {
            log.warn("候选论文确认纳入异常 referenceId={} error={}", reference.getId(), safeMessage(ex));
            String message = "纳入失败：" + safeMessage(ex);
            updateReferenceExtractionStatus(projectId, reference.getId(), "FAILED", message, null);
            return new ReferenceIncludeItemResponse(reference.getId(), title, "FAILED", null,
                    reference.getFileId(), reference.getDownloadStatus(), message);
        }
    }

    private void markIncluded(Long projectId, Long referenceId, Long paperId, Long userId) {
        referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                .eq("id", referenceId)
                .eq("project_id", projectId)
                .eq("deleted", 0L)
                .set("included_status", CandidateRules.INCLUDED_YES)
                .set("included_paper_id", paperId)
                .set("included_at", LocalDateTime.now())
                .set("updated_at", LocalDateTime.now())
                .set("updated_by", userId));
    }

    private void ensureBasicExtraction(Long projectId, Paper paper, Long userId) {
        if (paper == null || paper.getId() == null) {
            return;
        }
        try {
            basicExtractionService.ensureForIncludedPaper(projectId, paper, userId);
        } catch (RuntimeException ex) {
            log.warn("纳入后触发基础信息提取失败 paperId={} error={}", paper.getId(), safeMessage(ex));
        }
    }

    private void updateReferenceExtractionStatus(Long projectId, Long referenceId, String status,
                                                 String error, Long extractionId) {
        referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                .eq("id", referenceId)
                .eq("project_id", projectId)
                .eq("deleted", 0L)
                .set("basic_extraction_status", status)
                .set("basic_extraction_error", truncate(error, MAX_ERROR_CHARS))
                .set("basic_extraction_id", extractionId)
                .set("updated_at", LocalDateTime.now()));
    }

    /** 解析任务失败时把失败原因回写到已确认纳入的候选记录 */
    public void onParseFailed(Long projectId, Long fileId, String reason, Long userId) {
        basicExtractionService.markParseFailed(projectId, fileId, reason, userId);
    }

    private String truncate(String value, int maxChars) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxChars ? trimmed.substring(0, maxChars) + "…" : trimmed;
    }

    // ------------------------------------------------------------------ 去重与加载

    private void loadProjectPaperIndex(Long projectId, Map<String, Paper> byDoi, Map<String, Paper> byTitle) {
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (links == null || links.isEmpty()) {
            return;
        }
        Set<Long> paperIds = new LinkedHashSet<>();
        for (ProjectPaper link : links) {
            if (link.getPaperId() != null) {
                paperIds.add(link.getPaperId());
            }
        }
        if (paperIds.isEmpty()) {
            return;
        }
        List<Paper> papers = paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                .in(Paper::getId, paperIds)
                .eq(Paper::getDeleted, 0L));
        if (papers == null) {
            return;
        }
        for (Paper paper : papers) {
            String doi = CandidateRules.normalizeDoi(paper.getDoi());
            if (doi != null) {
                byDoi.putIfAbsent(doi, paper);
            }
            String titleKey = CandidateRules.normalizeTitle(paper.getTitle());
            if (titleKey != null) {
                byTitle.putIfAbsent(titleKey, paper);
            }
        }
    }

    private Paper findProjectDuplicate(ReferencePaper reference, Map<String, Paper> byDoi, Map<String, Paper> byTitle) {
        String doi = CandidateRules.normalizeDoi(reference.getDoi());
        if (doi != null && byDoi.containsKey(doi)) {
            return byDoi.get(doi);
        }
        String titleKey = CandidateRules.normalizeTitle(reference.getTitle());
        if (titleKey != null && byTitle.containsKey(titleKey)) {
            return byTitle.get(titleKey);
        }
        return null;
    }

    private Paper findActivePaper(Long paperId) {
        if (paperId == null) {
            return null;
        }
        Paper paper = paperMapper.selectById(paperId);
        return paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L) ? null : paper;
    }

    private Paper findPaperByFileId(Long fileId) {
        List<Paper> rows = paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                .eq(Paper::getFileId, fileId)
                .eq(Paper::getDeleted, 0L)
                .orderByDesc(Paper::getId)
                .last("LIMIT 1"));
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    private List<Long> normalizeSelection(List<Long> referenceIds) {
        if (referenceIds == null || referenceIds.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择需要纳入项目文献的候选论文");
        }
        Set<Long> unique = new LinkedHashSet<>();
        for (Long id : referenceIds) {
            if (id != null) {
                unique.add(id);
            }
        }
        if (unique.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择需要纳入项目文献的候选论文");
        }
        if (unique.size() > MAX_INCLUDE_BATCH) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "单次确认纳入最多支持 " + MAX_INCLUDE_BATCH + " 篇论文");
        }
        return new ArrayList<>(unique);
    }

    private List<ReferencePaper> loadValidatedTargets(Long projectId, Long corePaperId, List<Long> ids) {
        List<ReferencePaper> rows = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .in(ReferencePaper::getId, ids)
                .orderByAsc(ReferencePaper::getId));
        List<ReferencePaper> safeRows = rows == null ? List.of() : rows;
        if (safeRows.size() != ids.size()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "部分候选不属于当前核心论文或已删除");
        }
        return safeRows;
    }

    private String safeMessage(Throwable throwable) {
        String message = throwable == null ? null : throwable.getMessage();
        return message == null || message.isBlank() ? "未知错误" : message;
    }
}
