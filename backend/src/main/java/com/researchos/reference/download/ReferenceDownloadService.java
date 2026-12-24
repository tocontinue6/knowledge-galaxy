package com.researchos.reference.download;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.ReferencePaperService;
import com.researchos.reference.dto.ReferencePaperResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 引用论文单篇 PDF 下载（阶段 6，指令 §2.6 – §2.9）：
 * 1. 校验项目/论文权限与引用文献归属；
 * 2. 仅允许可靠匹配（MATCHED / CANDIDATE）的引用文献下载；
 * 3. 状态流转 PENDING/失败 -> DOWNLOADING -> SUCCESS / NO_OPEN_ACCESS / SUBSCRIPTION_REQUIRED /
 *    DOWNLOAD_FAILED / INVALID_PDF，失败原因落库；
 * 4. 成功后复用 biz_file 记录（来源 REFERENCE_DOWNLOAD、版本类型、关联引用文献）并写入项目/核心论文/关联文献目录；
 * 5. 哈希去重，失败时不生成空文件；单篇重复请求幂等返回已有成功文件。
 */
@Service
public class ReferenceDownloadService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDownloadService.class);

    public static final String SOURCE_REFERENCE_DOWNLOAD = "REFERENCE_DOWNLOAD";
    /** 向后追踪（被引文献）下载来源，与向前追溯参考文献区分记录 */
    public static final String SOURCE_CITING_DOWNLOAD = "CITING_DOWNLOAD";
    /** 用户手动导入来源（由既有上传/DOI 导入链路写入，本模块保留统一定义） */
    public static final String SOURCE_MANUAL_IMPORT = "MANUAL_IMPORT";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_DOWNLOADING = "DOWNLOADING";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_NO_OPEN_ACCESS = "NO_OPEN_ACCESS";
    public static final String STATUS_SUBSCRIPTION_REQUIRED = "SUBSCRIPTION_REQUIRED";
    public static final String STATUS_DOWNLOAD_FAILED = "DOWNLOAD_FAILED";
    public static final String STATUS_INVALID_PDF = "INVALID_PDF";
    public static final String STATUS_MANUAL_UPLOADED = "MANUAL_UPLOADED";
    public static final Set<String> FAILURE_STATUSES = Set.of(
            STATUS_NO_OPEN_ACCESS, STATUS_SUBSCRIPTION_REQUIRED, STATUS_DOWNLOAD_FAILED, STATUS_INVALID_PDF);
    public static final Set<String> SUCCESS_STATUSES = Set.of(STATUS_SUCCESS, STATUS_MANUAL_UPLOADED);
    private static final Set<String> DOWNLOADABLE_MATCH_STATUSES = Set.of("MATCHED", "CANDIDATE");
    private static final int MAX_REASON_CHARS = 500;
    private static final int MAX_SOURCE_CHARS = 64;

    private final PaperService paperService;
    private final ReferencePaperMapper referencePaperMapper;
    private final ReferencePaperService referencePaperService;
    private final FileMapper fileMapper;
    private final StorageService storageService;
    private final PdfDownloadClient pdfDownloadClient;
    private final AuditService auditService;
    private final CorePaperFolderService corePaperFolderService;
    private final TaskService taskService;
    private final ConcurrentHashMap<Long, Object> referenceLocks = new ConcurrentHashMap<>();
    private final Object fileCreationLock = new Object();

    public ReferenceDownloadService(PaperService paperService, ReferencePaperMapper referencePaperMapper,
                                    ReferencePaperService referencePaperService, FileMapper fileMapper,
                                    StorageService storageService, PdfDownloadClient pdfDownloadClient,
                                    AuditService auditService, CorePaperFolderService corePaperFolderService,
                                    TaskService taskService) {
        this.paperService = paperService;
        this.referencePaperMapper = referencePaperMapper;
        this.referencePaperService = referencePaperService;
        this.fileMapper = fileMapper;
        this.storageService = storageService;
        this.pdfDownloadClient = pdfDownloadClient;
        this.auditService = auditService;
        this.corePaperFolderService = corePaperFolderService;
        this.taskService = taskService;
    }

    /**
     * 单篇引用论文 PDF 获取。业务失败（无公开全文、订阅、链接失效、HTML 登录页、PDF 损坏等）
     * 不抛异常，而是持久化下载状态并返回最新引用文献响应，便于前端展示与重试。
     */
    public ReferencePaperResponse download(Long projectId, Long corePaperId, Long referenceId,
                                           Long userId, String roleCode) {
        return downloadWithOutcome(projectId, corePaperId, referenceId, userId, roleCode).reference();
    }

    /**
     * 单篇下载并返回实际使用的来源地址（供阶段 7 批量任务明细记录 source_url）。
     */
    public DownloadOutcome downloadWithOutcome(Long projectId, Long corePaperId, Long referenceId,
                                               Long userId, String roleCode) {
        Paper corePaper = paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        corePaperFolderService.ensurePlacedForPaper(projectId, corePaper, userId);
        Object lock = referenceLocks.computeIfAbsent(referenceId, key -> new Object());
        synchronized (lock) {
            ReferencePaper reference = requireReference(projectId, corePaperId, referenceId);
            if (isAlreadyDownloaded(reference, projectId)) {
                log.info("引用论文已存在成功文件，幂等返回 referenceId={} fileId={}",
                        referenceId, reference.getFileId());
                return new DownloadOutcome(referencePaperService.toResponse(reference), null);
            }
            ensureDownloadable(reference);
            markDownloading(reference, userId);
            try {
                PdfDownloadClient.ResolvedPdf resolved = pdfDownloadClient.download(reference);
                SavedFile saved = saveFile(projectId, corePaper, reference, resolved, userId);
                applySuccess(reference, saved, resolved, userId);
                Long parseTaskId = enqueueParseTaskSafely(projectId, saved.fileId(), userId);
                log.info("引用论文 PDF 下载完成 referenceId={} fileId={} source={} version={} size={} parseTaskId={}",
                        referenceId, saved.fileId(), resolved.fileSource(), resolved.versionType(),
                        resolved.payload().content().length, parseTaskId);
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("referenceId", referenceId);
                detail.put("fileId", saved.fileId());
                detail.put("filePath", saved.storageKey());
                detail.put("fileSource", truncate(resolved.fileSource(), MAX_SOURCE_CHARS));
                detail.put("versionType", resolved.versionType());
                detail.put("size", resolved.payload().content().length);
                detail.put("checksum", saved.checksum());
                detail.put("parseTaskId", parseTaskId);
                auditService.record(userId, "REFERENCE_DOWNLOAD", "REFERENCE_PAPER", referenceId, detail);
                String sourceUrl = resolved.sourceUrl() != null && !resolved.sourceUrl().isBlank()
                        ? resolved.sourceUrl() : resolved.finalUrl();
                return new DownloadOutcome(referencePaperService.toResponse(reference), sourceUrl);
            } catch (UnsafeDownloadUrlException ex) {
                return fail(reference, STATUS_DOWNLOAD_FAILED,
                        "来源地址不符合安全策略：" + safeMessage(ex), userId, null);
            } catch (PdfDownloadException ex) {
                return fail(reference, normalizeFailureStatus(ex.getStatus()), ex.getMessage(), userId,
                        ex.getSourceUrl());
            } catch (BusinessException ex) {
                return fail(reference, STATUS_DOWNLOAD_FAILED,
                        ex.getMessage() == null ? "文件保存失败" : ex.getMessage(), userId, null);
            } catch (RuntimeException ex) {
                log.error("引用论文 PDF 下载出现未预期异常 referenceId={}", referenceId, ex);
                return fail(reference, STATUS_DOWNLOAD_FAILED,
                        "下载失败：" + safeMessage(ex), userId, null);
            }
        }
    }

    /**
     * 阶段 9 多版本管理：尝试将已成功获取的引用论文升级为更高优先级来源版本。
     * 仅当新候选版本优先级严格高于当前版本时才替换；无更高版本或新下载失败时保持现有文件不变。
     */
    public DownloadOutcome upgradeVersion(Long projectId, Long corePaperId, Long referenceId,
                                          Long userId, String roleCode) {
        Paper corePaper = paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        corePaperFolderService.ensurePlacedForPaper(projectId, corePaper, userId);
        Object lock = referenceLocks.computeIfAbsent(referenceId, key -> new Object());
        synchronized (lock) {
            ReferencePaper reference = requireReference(projectId, corePaperId, referenceId);
            ensureDownloadable(reference);
            if (!STATUS_SUCCESS.equals(reference.getDownloadStatus()) || reference.getFileId() == null) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "仅已成功获取全文的引用论文支持来源版本升级");
            }
            String currentVersion = reference.getVersionType();
            int currentRank = versionRank(currentVersion);
            if (currentRank <= 0) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "当前已是最高优先级版本（出版社正式版），无需升级");
            }
            PdfDownloadClient.ResolvedPdf resolved;
            try {
                resolved = pdfDownloadClient.download(reference);
            } catch (UnsafeDownloadUrlException ex) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "未找到更高优先级版本：" + safeMessage(ex));
            } catch (PdfDownloadException ex) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "未找到更高优先级版本：" + safeMessage(ex));
            } catch (RuntimeException ex) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "来源版本升级失败：" + safeMessage(ex));
            }
            int newRank = versionRank(resolved.versionType());
            if (newRank >= currentRank) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "未找到比当前版本（" + versionLabel(currentVersion) + "）优先级更高的来源版本");
            }

            Long oldFileId = reference.getFileId();
            String oldFilePath = reference.getFilePath();
            SavedFile saved = saveFile(projectId, corePaper, reference, resolved, userId);
            applySuccess(reference, saved, resolved, userId);
            Long parseTaskId = enqueueParseTaskSafely(projectId, saved.fileId(), userId);
            if (oldFileId != null && !oldFileId.equals(saved.fileId())) {
                cleanupSupersededFile(projectId, oldFileId, oldFilePath, userId);
            }
            String sourceUrl = resolved.sourceUrl() != null && !resolved.sourceUrl().isBlank()
                    ? resolved.sourceUrl() : resolved.finalUrl();
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("referenceId", referenceId);
            detail.put("oldVersionType", currentVersion);
            detail.put("newVersionType", resolved.versionType());
            detail.put("oldFileId", oldFileId);
            detail.put("newFileId", saved.fileId());
            detail.put("parseTaskId", parseTaskId);
            detail.put("sourceUrl", sourceUrl);
            auditService.record(userId, "REFERENCE_VERSION_UPGRADE", "REFERENCE_PAPER", referenceId, detail);
            log.info("引用论文来源版本升级完成 referenceId={} {} -> {} fileId={} -> {}",
                    referenceId, currentVersion, resolved.versionType(), oldFileId, saved.fileId());
            return new DownloadOutcome(referencePaperService.toResponse(reference), sourceUrl);
        }
    }

    private int versionRank(String versionType) {
        if ("PUBLISHER".equalsIgnoreCase(versionType)) {
            return 0;
        }
        if ("REPOSITORY".equalsIgnoreCase(versionType)) {
            return 1;
        }
        if ("PREPRINT".equalsIgnoreCase(versionType)) {
            return 2;
        }
        return 3;
    }

    private String versionLabel(String versionType) {
        return switch (versionRank(versionType)) {
            case 0 -> "出版社正式版";
            case 1 -> "仓储版";
            case 2 -> "预印本";
            default -> "未知版本";
        };
    }

    private void cleanupSupersededFile(Long projectId, Long oldFileId, String oldStorageKey, Long userId) {
        List<ReferencePaper> stillUsed = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getFileId, oldFileId)
                .eq(ReferencePaper::getDeleted, 0L)
                .last("LIMIT 1"));
        if (stillUsed != null && !stillUsed.isEmpty()) {
            return;
        }
        StoredFile oldFile = fileMapper.selectById(oldFileId);
        String storageKey = oldStorageKey != null && !oldStorageKey.isBlank()
                ? oldStorageKey : (oldFile == null ? null : oldFile.getStorageKey());
        LocalDateTime now = LocalDateTime.now();
        fileMapper.update(null, new UpdateWrapper<StoredFile>()
                .eq("id", oldFileId)
                .eq("project_id", projectId)
                .eq("deleted", 0L)
                .setSql("deleted = id")
                .set("updated_by", userId)
                .set("updated_at", now));
        if (storageKey != null && !storageKey.isBlank() && storageService.exists(storageKey)) {
            storageService.delete(storageKey);
        }
    }

    private ReferencePaper requireReference(Long projectId, Long corePaperId, Long referenceId) {
        ReferencePaper reference = referencePaperMapper.selectOne(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getId, referenceId)
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L));
        if (reference == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "引用文献不存在或已删除");
        }
        return reference;
    }

    private boolean isAlreadyDownloaded(ReferencePaper reference, Long projectId) {
        if (!STATUS_SUCCESS.equals(reference.getDownloadStatus()) || reference.getFileId() == null) {
            return false;
        }
        StoredFile file = fileMapper.selectById(reference.getFileId());
        if (file == null || (file.getDeleted() != null && file.getDeleted() != 0L)) {
            return false;
        }
        if (file.getProjectId() == null || !file.getProjectId().equals(projectId)) {
            return false;
        }
        return file.getStorageKey() != null && !file.getStorageKey().isBlank()
                && storageService.exists(file.getStorageKey());
    }

    private void ensureDownloadable(ReferencePaper reference) {
        String matchStatus = reference.getMatchStatus();
        String matchConfidence = reference.getMatchConfidence();
        if (matchStatus == null || "UNMATCHED".equals(matchStatus)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "该引用文献尚未完成学术检索匹配，不能下载");
        }
        if ("FAILED".equals(matchStatus) || "LOW".equals(matchConfidence)
                || !DOWNLOADABLE_MATCH_STATUSES.contains(matchStatus)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "该引用文献无可靠匹配候选，不能下载");
        }
    }

    /** 引用文献是否具备可下载的匹配等级（与单篇下载校验一致）。 */
    public static boolean isDownloadable(ReferencePaper reference) {
        if (reference == null) {
            return false;
        }
        String matchStatus = reference.getMatchStatus();
        String matchConfidence = reference.getMatchConfidence();
        if (matchStatus == null || "UNMATCHED".equals(matchStatus)) {
            return false;
        }
        return !"FAILED".equals(matchStatus) && !"LOW".equals(matchConfidence)
                && DOWNLOADABLE_MATCH_STATUSES.contains(matchStatus);
    }

    private void markDownloading(ReferencePaper reference, Long userId) {
        LocalDateTime now = LocalDateTime.now();
        referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                .eq("id", reference.getId())
                .eq("project_id", reference.getProjectId())
                .eq("core_paper_id", reference.getCorePaperId())
                .set("download_status", STATUS_DOWNLOADING)
                .set("failure_reason", null)
                .set("updated_at", now)
                .set("updated_by", userId));
        reference.setDownloadStatus(STATUS_DOWNLOADING);
        reference.setFailureReason(null);
    }

    private SavedFile saveFile(Long projectId, Paper corePaper, ReferencePaper reference,
                               PdfDownloadClient.ResolvedPdf resolved, Long userId) {
        byte[] bytes = resolved.payload().content();
        String checksum = sha256(bytes);
        Long relatedFolderId = corePaperFolderService.ensureRelatedFolder(projectId, corePaper, userId);
        long targetFolderId = relatedFolderId == null ? 0L : relatedFolderId;
        String fileSource = isCitingReference(reference) ? SOURCE_CITING_DOWNLOAD : SOURCE_REFERENCE_DOWNLOAD;
        StoredFile duplicated = findDuplicateReferenceFile(projectId, checksum);
        if (duplicated != null) {
            log.info("引用论文 PDF 命中项目内哈希去重 referenceId={} existingFileId={} checksum={}",
                    reference.getId(), duplicated.getId(), checksum);
            return new SavedFile(duplicated.getId(), duplicated.getStorageKey(),
                    resolved.versionType(), checksum);
        }

        String coreFolder = ReferenceDownloadPaths.coreFolderName(corePaper.getTitle(), corePaper.getId());
        String baseFileName = ReferenceDownloadPaths.referenceFileName(reference);
        String storageKey;
        synchronized (fileCreationLock) {
            storageKey = ReferenceDownloadPaths.uniqueStorageKey(projectId, coreFolder, baseFileName,
                    storageService::exists);
            try {
                storageService.store(storageKey, new ByteArrayInputStream(bytes));
            } catch (RuntimeException ex) {
                storageService.delete(storageKey);
                throw ex;
            }
        }

        StoredFile record = new StoredFile();
        record.setProjectId(projectId);
        record.setFolderId(targetFolderId);
        record.setFileName(storageKey.substring(storageKey.lastIndexOf('/') + 1));
        record.setFileType("PDF");
        record.setFileSize((long) bytes.length);
        record.setStorageKey(storageKey);
        record.setChecksum(checksum);
        record.setProcessStatus("UPLOADED");
        record.setSource(fileSource);
        record.setVersionType(resolved.versionType());
        record.setReferencePaperId(reference.getId());
        record.setCreatedBy(userId);
        record.setUpdatedBy(userId);
        record.setDeleted(0L);
        try {
            fileMapper.insert(record);
        } catch (RuntimeException ex) {
            storageService.delete(storageKey);
            throw ex;
        }
        return new SavedFile(record.getId(), storageKey, resolved.versionType(), checksum);
    }

    /**
     * 让引用论文 PDF 和用户上传的 PDF 一样进入文献解析流程：
     * 解析成功后生成 Paper、项目文献关联、页/分块与向量任务，随后可在线阅读、构建知识图谱与分析。
     * 已有完成/进行中解析任务的文件不重复建任务。
     */
    private Long enqueueParseTaskSafely(Long projectId, Long fileId, Long userId) {
        if (fileId == null) {
            return null;
        }
        try {
            TaskRecord latest = taskService.findLatestParseTask(fileId);
            if (latest != null) {
                String status = latest.getStatus();
                if ("COMPLETED".equals(status) || "PENDING".equals(status) || "RUNNING".equals(status)) {
                    return latest.getId();
                }
            }
            StoredFile patch = new StoredFile();
            patch.setId(fileId);
            patch.setProcessStatus("UPLOADED");
            patch.setErrorMessage(null);
            fileMapper.updateById(patch);
            TaskRecord task = taskService.createParseTask(projectId, userId, fileId);
            return task == null ? null : task.getId();
        } catch (RuntimeException ex) {
            log.warn("引用论文 PDF 创建解析任务失败 fileId={} error={}", fileId, safeMessage(ex));
            return null;
        }
    }

    /** 同一项目内同一篇论文只保存一份：按内容哈希在项目范围内复用已有文件（含用户上传与其他来源下载）。 */
    private StoredFile findDuplicateReferenceFile(Long projectId, String checksum) {
        List<StoredFile> duplicates = fileMapper.selectList(new LambdaQueryWrapper<StoredFile>()
                .eq(StoredFile::getProjectId, projectId)
                .eq(StoredFile::getChecksum, checksum)
                .in(StoredFile::getSource, List.of("UPLOAD", SOURCE_REFERENCE_DOWNLOAD, SOURCE_CITING_DOWNLOAD))
                .eq(StoredFile::getDeleted, 0L)
                .orderByAsc(StoredFile::getId)
                .last("LIMIT 5"));
        for (StoredFile candidate : duplicates) {
            if (candidate.getStorageKey() != null && storageService.exists(candidate.getStorageKey())) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isCitingReference(ReferencePaper reference) {
        return reference != null && "CITING".equals(reference.getSourceType());
    }

    private void applySuccess(ReferencePaper reference, SavedFile saved,
                              PdfDownloadClient.ResolvedPdf resolved, Long userId) {
        LocalDateTime now = LocalDateTime.now();
        String fileSource = truncate(resolved.fileSource(), MAX_SOURCE_CHARS);
        referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                .eq("id", reference.getId())
                .eq("project_id", reference.getProjectId())
                .eq("core_paper_id", reference.getCorePaperId())
                .set("download_status", STATUS_SUCCESS)
                .set("file_id", saved.fileId())
                .set("file_path", saved.storageKey())
                .set("file_source", fileSource)
                .set("version_type", resolved.versionType())
                .set("failure_reason", null)
                .set("updated_at", now)
                .set("updated_by", userId));
        reference.setDownloadStatus(STATUS_SUCCESS);
        reference.setFileId(saved.fileId());
        reference.setFilePath(saved.storageKey());
        reference.setFileSource(fileSource);
        reference.setVersionType(resolved.versionType());
        reference.setFailureReason(null);
        reference.setUpdatedAt(now);
        reference.setUpdatedBy(userId);
    }

    private DownloadOutcome fail(ReferencePaper reference, String status, String reason, Long userId,
                                 String sourceUrl) {
        String normalizedStatus = normalizeFailureStatus(status);
        String failureReason = truncate(reason == null || reason.isBlank() ? "下载失败" : reason,
                MAX_REASON_CHARS);
        LocalDateTime now = LocalDateTime.now();
        referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                .eq("id", reference.getId())
                .eq("project_id", reference.getProjectId())
                .eq("core_paper_id", reference.getCorePaperId())
                .set("download_status", normalizedStatus)
                .set("file_id", null)
                .set("file_path", null)
                .set("file_source", null)
                .set("version_type", null)
                .set("failure_reason", failureReason)
                .set("updated_at", now)
                .set("updated_by", userId));
        reference.setDownloadStatus(normalizedStatus);
        reference.setFileId(null);
        reference.setFilePath(null);
        reference.setFileSource(null);
        reference.setVersionType(null);
        reference.setFailureReason(failureReason);
        reference.setUpdatedAt(now);
        reference.setUpdatedBy(userId);
        log.warn("引用论文 PDF 下载未成功 referenceId={} status={} reason={}",
                reference.getId(), normalizedStatus, failureReason);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("referenceId", reference.getId());
        detail.put("downloadStatus", normalizedStatus);
        detail.put("failureReason", failureReason);
        auditService.record(userId, "REFERENCE_DOWNLOAD_FAILED", "REFERENCE_PAPER", reference.getId(), detail);
        return new DownloadOutcome(referencePaperService.toResponse(reference), sourceUrl);
    }

    private String normalizeFailureStatus(String status) {
        return status != null && FAILURE_STATUSES.contains(status)
                ? status : STATUS_DOWNLOAD_FAILED;
    }

    private String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private String truncate(String value, int maxChars) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxChars ? trimmed.substring(0, maxChars) : trimmed;
    }

    private String safeMessage(Throwable throwable) {
        String message = throwable == null ? null : throwable.getMessage();
        return message == null || message.isBlank() ? "未知错误" : message;
    }

    private record SavedFile(Long fileId, String storageKey, String versionType, String checksum) {
    }

    /** 单篇下载结果：引用文献响应 + 实际来源地址（幂等命中已有文件时来源地址为空）。 */
    public record DownloadOutcome(ReferencePaperResponse reference, String sourceUrl) {
    }
}
