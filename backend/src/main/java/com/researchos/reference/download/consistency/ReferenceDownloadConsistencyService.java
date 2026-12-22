package com.researchos.reference.download.consistency;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.download.ReferenceDownloadService;
import com.researchos.reference.download.batch.ReferenceDownloadTask;
import com.researchos.reference.download.batch.mapper.ReferenceDownloadTaskMapper;
import com.researchos.reference.download.batch.ReferenceDownloadBatchService;
import com.researchos.reference.dto.ReferenceConsistencyIssueResponse;
import com.researchos.reference.dto.ReferenceConsistencyReportResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 阶段 9：引用论文文件与状态一致性巡检/修复。
 *
 * 检查并修复：
 * 1. 成功状态引用缺少文件记录、文件记录不存在或跨项目、文件类型/来源异常；
 * 2. 文件记录与实际磁盘文件不一致（不存在、大小不一致、PDF 头无效、SHA-256 不一致）；
 * 3. 非成功状态残留文件字段、无活动任务的 DOWNLOADING 僵死状态；
 * 4. 同一项目下内容重复的引用下载文件合并去重（引用记录改指向保留文件）；
 * 5. 未被任何引用文献关联的引用下载文件记录与磁盘文件清理；
 * 6. 权限与项目隔离：仅操作当前项目；存在进行中批量任务时拒绝修复。
 */
@Service
public class ReferenceDownloadConsistencyService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDownloadConsistencyService.class);

    public static final String ISSUE_MISSING_FILE_ID = "MISSING_FILE_ID";
    public static final String ISSUE_MISSING_FILE_RECORD = "MISSING_FILE_RECORD";
    public static final String ISSUE_CROSS_PROJECT_FILE = "CROSS_PROJECT_FILE";
    public static final String ISSUE_INVALID_FILE_SOURCE = "INVALID_FILE_SOURCE";
    public static final String ISSUE_FILE_PATH_MISMATCH = "FILE_PATH_MISMATCH";
    public static final String ISSUE_MISSING_PHYSICAL_FILE = "MISSING_PHYSICAL_FILE";
    public static final String ISSUE_FILE_SIZE_MISMATCH = "FILE_SIZE_MISMATCH";
    public static final String ISSUE_CHECKSUM_MISMATCH = "CHECKSUM_MISMATCH";
    public static final String ISSUE_INVALID_PDF_FILE = "INVALID_PDF_FILE";
    public static final String ISSUE_STALE_FILE_REFERENCE = "STALE_FILE_REFERENCE";
    public static final String ISSUE_STUCK_DOWNLOADING = "STUCK_DOWNLOADING";
    public static final String ISSUE_DUPLICATE_DOWNLOAD_FILE = "DUPLICATE_DOWNLOAD_FILE";
    public static final String ISSUE_ORPHAN_DOWNLOAD_FILE = "ORPHAN_DOWNLOAD_FILE";

    private static final Set<String> ACTIVE_TASK_STATUSES = Set.of(
            ReferenceDownloadBatchService.TASK_STATUS_PENDING,
            ReferenceDownloadBatchService.TASK_STATUS_RUNNING);
    private static final int MAX_REASON_CHARS = 500;

    private final PaperService paperService;
    private final ReferencePaperMapper referencePaperMapper;
    private final ReferenceDownloadTaskMapper taskMapper;
    private final FileMapper fileMapper;
    private final StorageService storageService;
    private final AuditService auditService;

    public ReferenceDownloadConsistencyService(PaperService paperService,
                                               ReferencePaperMapper referencePaperMapper,
                                               ReferenceDownloadTaskMapper taskMapper,
                                               FileMapper fileMapper,
                                               StorageService storageService,
                                               AuditService auditService) {
        this.paperService = paperService;
        this.referencePaperMapper = referencePaperMapper;
        this.taskMapper = taskMapper;
        this.fileMapper = fileMapper;
        this.storageService = storageService;
        this.auditService = auditService;
    }

    public ReferenceConsistencyReportResponse check(Long projectId, Long corePaperId,
                                                    Long userId, String roleCode) {
        return run(projectId, corePaperId, userId, roleCode, false);
    }

    public ReferenceConsistencyReportResponse repair(Long projectId, Long corePaperId,
                                                     Long userId, String roleCode) {
        return run(projectId, corePaperId, userId, roleCode, true);
    }

    private ReferenceConsistencyReportResponse run(Long projectId, Long corePaperId,
                                                   Long userId, String roleCode, boolean repair) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        boolean activeTask = hasActiveTask(projectId, corePaperId);
        if (repair && activeTask) {
            throw new BusinessException(ResultCode.STATE_CONFLICT,
                    "当前论文有进行中的引用论文下载任务，请等待完成后再执行一致性修复");
        }

        List<ReferencePaper> references = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByAsc(ReferencePaper::getReferenceIndex)
                .orderByAsc(ReferencePaper::getId));
        if (references == null) {
            references = List.of();
        }

        Set<Long> currentReferenceIds = new HashSet<>();
        Set<Long> currentReferencedFileIds = new HashSet<>();
        for (ReferencePaper reference : references) {
            if (reference.getId() != null) {
                currentReferenceIds.add(reference.getId());
            }
            if (reference.getFileId() != null) {
                currentReferencedFileIds.add(reference.getFileId());
            }
        }
        Set<Long> projectReferencedFileIds = loadProjectReferencedFileIds(projectId);

        List<StoredFile> projectFiles = fileMapper.selectList(new LambdaQueryWrapper<StoredFile>()
                .eq(StoredFile::getProjectId, projectId)
                .eq(StoredFile::getSource, ReferenceDownloadService.SOURCE_REFERENCE_DOWNLOAD)
                .eq(StoredFile::getDeleted, 0L)
                .orderByAsc(StoredFile::getId));
        Map<Long, StoredFile> filesById = new LinkedHashMap<>();
        if (projectFiles != null) {
            for (StoredFile file : projectFiles) {
                boolean relatedToCurrentPaper = currentReferencedFileIds.contains(file.getId())
                        || (file.getReferencePaperId() != null
                        && currentReferenceIds.contains(file.getReferencePaperId()));
                if (relatedToCurrentPaper) {
                    filesById.put(file.getId(), file);
                }
            }
        }

        List<ReferenceConsistencyIssueResponse> issues = new ArrayList<>();
        Set<Long> invalidProjectFileIds = new LinkedHashSet<>();
        for (ReferencePaper reference : references) {
            inspectReference(projectId, reference, userId, repair, activeTask, filesById,
                    invalidProjectFileIds, issues);
        }

        if (repair) {
            mergeDuplicateFiles(projectId, references, filesById, issues, userId);
            Set<Long> latestProjectReferencedFileIds = loadProjectReferencedFileIds(projectId);
            cleanupUnreferencedFiles(projectId, filesById, latestProjectReferencedFileIds, issues, userId);
        } else {
            reportFileLevelIssues(filesById, projectReferencedFileIds, issues);
        }

        int successReferences = (int) references.stream()
                .filter(ref -> ReferenceDownloadService.SUCCESS_STATUSES.contains(ref.getDownloadStatus()))
                .count();
        Set<Long> inconsistentReferenceIds = new HashSet<>();
        for (ReferenceConsistencyIssueResponse issue : issues) {
            if (issue.referenceId() != null && !issue.repaired()) {
                inconsistentReferenceIds.add(issue.referenceId());
            }
        }
        int consistentReferences = Math.max(0, references.size() - inconsistentReferenceIds.size());
        int fixedCount = (int) issues.stream().filter(ReferenceConsistencyIssueResponse::repaired).count();

        if (repair && fixedCount > 0) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("projectId", projectId);
            detail.put("corePaperId", corePaperId);
            detail.put("totalReferences", references.size());
            detail.put("fixedCount", fixedCount);
            detail.put("issueTypes", issues.stream().filter(ReferenceConsistencyIssueResponse::repaired)
                    .map(ReferenceConsistencyIssueResponse::issueType).distinct().toList());
            auditService.record(userId, "REFERENCE_CONSISTENCY_REPAIR", "PAPER", corePaperId, detail);
            log.info("引用论文文件一致性修复完成 projectId={} corePaperId={} fixedCount={}",
                    projectId, corePaperId, fixedCount);
        }
        return new ReferenceConsistencyReportResponse(projectId, corePaperId, references.size(),
                successReferences, consistentReferences, fixedCount, repair, issues);
    }

    private boolean hasActiveTask(Long projectId, Long corePaperId) {
        List<ReferenceDownloadTask> active = taskMapper.selectList(new LambdaQueryWrapper<ReferenceDownloadTask>()
                .eq(ReferenceDownloadTask::getProjectId, projectId)
                .eq(ReferenceDownloadTask::getCorePaperId, corePaperId)
                .eq(ReferenceDownloadTask::getDeleted, 0L)
                .in(ReferenceDownloadTask::getTaskStatus, ACTIVE_TASK_STATUSES)
                .last("LIMIT 1"));
        return active != null && !active.isEmpty();
    }

    private void inspectReference(Long projectId, ReferencePaper reference, Long userId, boolean repair,
                                  boolean activeTask, Map<Long, StoredFile> filesById,
                                  Set<Long> invalidProjectFileIds,
                                  List<ReferenceConsistencyIssueResponse> issues) {
        String status = reference.getDownloadStatus();
        Long fileId = reference.getFileId();
        if (ReferenceDownloadService.SUCCESS_STATUSES.contains(status)) {
            if (fileId == null) {
                addIssue(issues, reference, null, ISSUE_MISSING_FILE_ID,
                        "下载状态为成功，但缺少关联文件记录", repair);
                if (repair) {
                    repairReferenceFailed(projectId, reference, userId, "关联文件记录缺失，请重新下载");
                }
                return;
            }
            StoredFile file = filesById.get(fileId);
            if (file == null) {
                file = fileMapper.selectById(fileId);
            }
            if (file == null || (file.getDeleted() != null && file.getDeleted() != 0L)) {
                addIssue(issues, reference, fileId, ISSUE_MISSING_FILE_RECORD,
                        "关联文件记录不存在或已删除", repair);
                if (repair) {
                    repairReferenceFailed(projectId, reference, userId, "关联文件记录不存在，请重新下载");
                }
                return;
            }
            if (!Objects.equals(file.getProjectId(), projectId)) {
                addIssue(issues, reference, fileId, ISSUE_CROSS_PROJECT_FILE,
                        "关联文件记录不属于当前项目，禁止跨项目引用", repair);
                if (repair) {
                    repairReferenceFailed(projectId, reference, userId, "关联文件归属异常，请重新下载");
                }
                return;
            }
            if (!"PDF".equalsIgnoreCase(file.getFileType())
                    || !ReferenceDownloadService.SOURCE_REFERENCE_DOWNLOAD.equals(file.getSource())) {
                addIssue(issues, reference, fileId, ISSUE_INVALID_FILE_SOURCE,
                        "关联文件不是引用论文下载文件（类型或来源异常）", repair);
                if (repair) {
                    repairReferenceFailed(projectId, reference, userId, "关联文件类型或来源异常，请重新下载");
                }
                return;
            }
            if (!Objects.equals(reference.getFilePath(), file.getStorageKey())) {
                addIssue(issues, reference, fileId, ISSUE_FILE_PATH_MISMATCH,
                        "引用记录文件路径与文件记录不一致", repair);
                if (repair) {
                    syncReferenceFilePath(projectId, reference, file, userId);
                }
            }
            PhysicalValidation validation = validatePhysicalFile(file);
            if (validation.issueType() != null) {
                addIssue(issues, reference, fileId, validation.issueType(), validation.message(), repair);
                if (repair) {
                    invalidProjectFileIds.add(fileId);
                    repairReferenceFailed(projectId, reference, userId,
                            validation.message() + "，请重新下载");
                }
            }
            return;
        }

        boolean stale = fileId != null || reference.getFilePath() != null
                || reference.getFileSource() != null || reference.getVersionType() != null;
        boolean stuck = ReferenceDownloadService.STATUS_DOWNLOADING.equals(status) && !activeTask;
        if (stale) {
            addIssue(issues, reference, fileId, ISSUE_STALE_FILE_REFERENCE,
                    "非成功状态仍残留文件字段", repair);
        }
        if (stuck) {
            addIssue(issues, reference, null, ISSUE_STUCK_DOWNLOADING,
                    "引用文献长期处于下载中且没有活动批量任务", repair);
        }
        if (repair && (stale || stuck)) {
            repairNonSuccessReference(projectId, reference, userId, stuck);
        }
    }

    private PhysicalValidation validatePhysicalFile(StoredFile file) {
        String storageKey = file.getStorageKey();
        if (storageKey == null || storageKey.isBlank() || !storageService.exists(storageKey)) {
            return new PhysicalValidation(ISSUE_MISSING_PHYSICAL_FILE, "实际 PDF 文件不存在");
        }
        Path path;
        try {
            path = storageService.resolve(storageKey);
            if (path == null || !Files.isRegularFile(path)) {
                return new PhysicalValidation(ISSUE_MISSING_PHYSICAL_FILE, "实际 PDF 文件不存在");
            }
            long size = Files.size(path);
            if (file.getFileSize() != null && file.getFileSize() > 0 && size != file.getFileSize()) {
                return new PhysicalValidation(ISSUE_FILE_SIZE_MISMATCH, "实际文件大小与文件记录不一致");
            }
            byte[] header = new byte[5];
            try (InputStream input = Files.newInputStream(path)) {
                int read = input.read(header);
                if (read < 5 || !isPdfHeader(header)) {
                    return new PhysicalValidation(ISSUE_INVALID_PDF_FILE, "实际文件不是有效 PDF");
                }
            }
            if (file.getChecksum() != null && !file.getChecksum().isBlank()) {
                String actualChecksum = sha256(path);
                if (!file.getChecksum().equalsIgnoreCase(actualChecksum)) {
                    return new PhysicalValidation(ISSUE_CHECKSUM_MISMATCH, "实际文件 SHA-256 与文件记录不一致");
                }
            }
            return PhysicalValidation.ok();
        } catch (IOException ex) {
            return new PhysicalValidation(ISSUE_MISSING_PHYSICAL_FILE, "读取实际 PDF 文件失败");
        }
    }

    private boolean isPdfHeader(byte[] header) {
        byte[] magic = {0x25, 0x50, 0x44, 0x46, 0x2D};
        for (int i = 0; i < magic.length; i++) {
            if (header[i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    private String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            try (InputStream input = Files.newInputStream(path)) {
                int read;
                while ((read = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private void repairReferenceFailed(Long projectId, ReferencePaper reference, Long userId, String reason) {
        String failureReason = truncate(reason, MAX_REASON_CHARS);
        LocalDateTime now = LocalDateTime.now();
        referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                .eq("id", reference.getId())
                .eq("project_id", projectId)
                .set("download_status", ReferenceDownloadService.STATUS_DOWNLOAD_FAILED)
                .set("file_id", null)
                .set("file_path", null)
                .set("file_source", null)
                .set("version_type", null)
                .set("failure_reason", failureReason)
                .set("updated_at", now)
                .set("updated_by", userId));
        reference.setDownloadStatus(ReferenceDownloadService.STATUS_DOWNLOAD_FAILED);
        reference.setFileId(null);
        reference.setFilePath(null);
        reference.setFileSource(null);
        reference.setVersionType(null);
        reference.setFailureReason(failureReason);
    }

    private void syncReferenceFilePath(Long projectId, ReferencePaper reference, StoredFile file, Long userId) {
        LocalDateTime now = LocalDateTime.now();
        referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                .eq("id", reference.getId())
                .eq("project_id", projectId)
                .set("file_path", file.getStorageKey())
                .set("updated_at", now)
                .set("updated_by", userId));
        reference.setFilePath(file.getStorageKey());
    }

    private void repairNonSuccessReference(Long projectId, ReferencePaper reference, Long userId, boolean stuck) {
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<ReferencePaper> wrapper = new UpdateWrapper<ReferencePaper>()
                .eq("id", reference.getId())
                .eq("project_id", projectId)
                .set("file_id", null)
                .set("file_path", null)
                .set("file_source", null)
                .set("version_type", null)
                .set("updated_at", now)
                .set("updated_by", userId);
        if (stuck) {
            wrapper.set("download_status", ReferenceDownloadService.STATUS_PENDING)
                    .set("failure_reason", null);
            reference.setDownloadStatus(ReferenceDownloadService.STATUS_PENDING);
            reference.setFailureReason(null);
        }
        referencePaperMapper.update(null, wrapper);
        reference.setFileId(null);
        reference.setFilePath(null);
        reference.setFileSource(null);
        reference.setVersionType(null);
    }

    private void mergeDuplicateFiles(Long projectId, List<ReferencePaper> references,
                                     Map<Long, StoredFile> filesById,
                                     List<ReferenceConsistencyIssueResponse> issues, Long userId) {
        Map<String, List<StoredFile>> groups = new HashMap<>();
        for (StoredFile file : filesById.values()) {
            if (file.getChecksum() == null || file.getChecksum().isBlank()) {
                continue;
            }
            groups.computeIfAbsent(file.getChecksum().toLowerCase(), key -> new ArrayList<>()).add(file);
        }
        for (List<StoredFile> group : groups.values()) {
            if (group.size() <= 1) {
                continue;
            }
            group.sort(Comparator.comparing(StoredFile::getId));
            StoredFile canonical = chooseCanonical(group, references);
            for (StoredFile duplicate : group) {
                if (Objects.equals(duplicate.getId(), canonical.getId())) {
                    continue;
                }
                repointReferencesToFile(projectId, references, duplicate.getId(), canonical, userId);
                softDeleteFile(projectId, duplicate, userId, !Objects.equals(duplicate.getStorageKey(),
                        canonical.getStorageKey()));
                filesById.remove(duplicate.getId());
                issues.add(new ReferenceConsistencyIssueResponse(
                        null, null, null, duplicate.getId(), ISSUE_DUPLICATE_DOWNLOAD_FILE,
                        "与文件 #" + canonical.getId() + " 内容重复，引用已合并并清理重复文件", true));
            }
        }
    }

    private StoredFile chooseCanonical(List<StoredFile> group, List<ReferencePaper> references) {
        Set<Long> referencedIds = new HashSet<>();
        for (ReferencePaper reference : references) {
            if (reference.getFileId() != null) {
                referencedIds.add(reference.getFileId());
            }
        }
        for (StoredFile file : group) {
            if (referencedIds.contains(file.getId())) {
                return file;
            }
        }
        return group.get(0);
    }

    private void repointReferencesToFile(Long projectId, List<ReferencePaper> references,
                                         Long fromFileId, StoredFile target, Long userId) {
        LocalDateTime now = LocalDateTime.now();
        referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                .eq("project_id", projectId)
                .eq("file_id", fromFileId)
                .eq("deleted", 0L)
                .set("file_id", target.getId())
                .set("file_path", target.getStorageKey())
                .set("updated_at", now)
                .set("updated_by", userId));
        for (ReferencePaper reference : references) {
            if (Objects.equals(reference.getFileId(), fromFileId)) {
                reference.setFileId(target.getId());
                reference.setFilePath(target.getStorageKey());
            }
        }
    }

    private Set<Long> loadProjectReferencedFileIds(Long projectId) {
        List<ReferencePaper> projectReferences = referencePaperMapper.selectList(
                new LambdaQueryWrapper<ReferencePaper>()
                        .eq(ReferencePaper::getProjectId, projectId)
                        .eq(ReferencePaper::getDeleted, 0L));
        Set<Long> referencedIds = new HashSet<>();
        if (projectReferences != null) {
            for (ReferencePaper reference : projectReferences) {
                if (reference.getFileId() != null) {
                    referencedIds.add(reference.getFileId());
                }
            }
        }
        return referencedIds;
    }

    private void cleanupUnreferencedFiles(Long projectId, Map<Long, StoredFile> filesById,
                                          Set<Long> projectReferencedFileIds,
                                          List<ReferenceConsistencyIssueResponse> issues, Long userId) {
        for (StoredFile file : new ArrayList<>(filesById.values())) {
            if (projectReferencedFileIds.contains(file.getId())) {
                continue;
            }
            softDeleteFile(projectId, file, userId, true);
            filesById.remove(file.getId());
            issues.add(new ReferenceConsistencyIssueResponse(
                    null, null, null, file.getId(), ISSUE_ORPHAN_DOWNLOAD_FILE,
                    "未被任何引用文献关联的引用下载文件记录已清理", true));
        }
    }

    private void reportFileLevelIssues(Map<Long, StoredFile> filesById,
                                       Set<Long> projectReferencedFileIds,
                                       List<ReferenceConsistencyIssueResponse> issues) {
        Map<String, List<StoredFile>> groups = new HashMap<>();
        for (StoredFile file : filesById.values()) {
            if (!projectReferencedFileIds.contains(file.getId())) {
                issues.add(new ReferenceConsistencyIssueResponse(
                        null, null, null, file.getId(), ISSUE_ORPHAN_DOWNLOAD_FILE,
                        "文件记录未被任何引用文献关联", false));
            }
            if (file.getChecksum() != null && !file.getChecksum().isBlank()) {
                groups.computeIfAbsent(file.getChecksum().toLowerCase(), key -> new ArrayList<>()).add(file);
            }
        }
        for (List<StoredFile> group : groups.values()) {
            if (group.size() <= 1) {
                continue;
            }
            group.sort(Comparator.comparing(StoredFile::getId));
            StoredFile canonical = group.get(0);
            for (int i = 1; i < group.size(); i++) {
                StoredFile duplicate = group.get(i);
                issues.add(new ReferenceConsistencyIssueResponse(
                        null, null, null, duplicate.getId(), ISSUE_DUPLICATE_DOWNLOAD_FILE,
                        "与文件 #" + canonical.getId() + " 内容重复", false));
            }
        }
    }

    private void softDeleteFile(Long projectId, StoredFile file, Long userId, boolean deletePhysical) {
        LocalDateTime now = LocalDateTime.now();
        fileMapper.update(null, new UpdateWrapper<StoredFile>()
                .eq("id", file.getId())
                .eq("project_id", projectId)
                .eq("deleted", 0L)
                .setSql("deleted = id")
                .set("updated_by", userId)
                .set("updated_at", now));
        if (deletePhysical && file.getStorageKey() != null && !file.getStorageKey().isBlank()
                && storageService.exists(file.getStorageKey())) {
            storageService.delete(file.getStorageKey());
        }
        file.setDeleted(file.getId());
    }

    private void addIssue(List<ReferenceConsistencyIssueResponse> issues, ReferencePaper reference,
                          Long fileId, String issueType, String message, boolean repaired) {
        issues.add(new ReferenceConsistencyIssueResponse(
                reference == null ? null : reference.getId(),
                reference == null ? null : reference.getReferenceIndex(),
                reference == null ? null : reference.getTitle(),
                fileId, issueType, message, repaired));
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

    private record PhysicalValidation(String issueType, String message) {
        static PhysicalValidation ok() {
            return new PhysicalValidation(null, null);
        }
    }
}
