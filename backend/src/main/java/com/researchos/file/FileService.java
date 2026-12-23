package com.researchos.file;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.file.dto.FileResponse;
import com.researchos.file.dto.FileUploadResponse;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageProperties;
import com.researchos.file.storage.StorageService;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * 文件用例。上传流程：
 * 校验归属 -> 校验目录 -> 校验大小与魔数 -> 计算摘要 -> 同项目去重 -> 落库 -> 落盘 -> 建解析任务。
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);
    private static final byte[] PDF_MAGIC = {0x25, 0x50, 0x44, 0x46, 0x2D};
    private static final byte[] ZIP_MAGIC = {0x50, 0x4B, 0x03, 0x04};
    private static final int MAX_PAGE_SIZE = 100;
    private static final String SOURCE_UPLOAD = "UPLOAD";
    private static final String SOURCE_REFERENCE_DOWNLOAD = "REFERENCE_DOWNLOAD";

    private final FileMapper fileMapper;
    private final FolderService folderService;
    private final TaskService taskService;
    private final StorageService storageService;
    private final StorageProperties storageProperties;
    private final ProjectAccessGuard accessGuard;

    public FileService(FileMapper fileMapper, FolderService folderService, TaskService taskService,
                       StorageService storageService, StorageProperties storageProperties,
                       ProjectAccessGuard accessGuard) {
        this.fileMapper = fileMapper;
        this.folderService = folderService;
        this.taskService = taskService;
        this.storageService = storageService;
        this.storageProperties = storageProperties;
        this.accessGuard = accessGuard;
    }

    public FileUploadResponse upload(Long projectId, Long userId, String roleCode,
                                     MultipartFile multipartFile, Long folderId) {
        accessGuard.require(projectId, userId, roleCode);
        long targetFolderId = folderId == null ? 0L : folderId;
        folderService.requireInProject(targetFolderId, projectId);

        if (multipartFile == null || multipartFile.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择要上传的文件");
        }
        long maxBytes = storageProperties.getUploadMaxSizeMb() * 1024 * 1024;
        if (multipartFile.getSize() > maxBytes) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "文件大小超过 " + storageProperties.getUploadMaxSizeMb() + "MB 限制");
        }

        byte[] bytes;
        try {
            bytes = multipartFile.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "读取上传文件失败");
        }
        String originalFilename = multipartFile.getOriginalFilename() == null ? ""
                : multipartFile.getOriginalFilename().toLowerCase();
        boolean pdf = originalFilename.endsWith(".pdf") && hasPdfMagic(bytes);
        boolean docx = originalFilename.endsWith(".docx") && hasZipMagic(bytes);
        if (!pdf && !docx) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "仅支持 PDF 与 DOCX 文件");
        }
        String fileType = pdf ? "PDF" : "DOCX";

        String checksum = sha256(bytes);
        List<StoredFile> duplicated = fileMapper.selectList(new LambdaQueryWrapper<StoredFile>()
                .eq(StoredFile::getProjectId, projectId)
                .eq(StoredFile::getChecksum, checksum)
                .eq(StoredFile::getDeleted, 0L)
                .ne(StoredFile::getProcessStatus, "FAILED")
                .ne(StoredFile::getSource, SOURCE_REFERENCE_DOWNLOAD)
                .last("LIMIT 1"));
        if (!duplicated.isEmpty()) {
            StoredFile existing = duplicated.get(0);
            TaskRecord task = taskService.findLatestParseTask(existing.getId());
            return new FileUploadResponse(existing.getId(), existing.getFileName(), existing.getFileSize(),
                    existing.getProcessStatus(), task == null ? null : task.getId(), true);
        }

        String originalName = sanitizeFileName(multipartFile.getOriginalFilename());
        String storageKey = "projects/" + projectId + "/files/"
                + UUID.randomUUID().toString().replace("-", "") + (pdf ? ".pdf" : ".docx");

        StoredFile record = new StoredFile();
        record.setProjectId(projectId);
        record.setFolderId(targetFolderId);
        record.setFileName(originalName);
        record.setFileType(fileType);
        record.setFileSize(multipartFile.getSize());
        record.setStorageKey(storageKey);
        record.setChecksum(checksum);
        record.setProcessStatus("UPLOADING");
        record.setSource(SOURCE_UPLOAD);
        record.setCreatedBy(userId);
        record.setUpdatedBy(userId);
        fileMapper.insert(record);

        try {
            storageService.store(storageKey, new ByteArrayInputStream(bytes));
        } catch (RuntimeException ex) {
            log.error("文件落盘失败 fileId={}", record.getId(), ex);
            updateStatus(record.getId(), "FAILED", "文件保存失败：" + ex.getMessage());
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "文件保存失败");
        }
        updateStatus(record.getId(), "UPLOADED", null);

        TaskRecord task = taskService.createParseTask(projectId, userId, record.getId());
        log.info("文件上传完成 fileId={} projectId={} size={} taskId={}", record.getId(), projectId,
                multipartFile.getSize(), task.getId());
        return new FileUploadResponse(record.getId(), originalName, multipartFile.getSize(), "UPLOADED",
                task.getId(), false);
    }

    /**
     * 由外部来源（如 Zotero 附件）写入 PDF 字节：复用上传的魔数校验、同项目哈希去重与落盘流程。
     * 返回同 checksum 的已有文件或新落盘文件；解析任务由调用方按文件状态决定是否创建。
     */
    public StoredFile storePdfBytes(Long projectId, Long userId, String fileName, byte[] bytes) {
        return storePdfBytes(projectId, userId, fileName, bytes, 0L);
    }

    /** 写入 PDF 字节到指定文件夹（0=根目录），供 DOI/标识符导入等外部来源使用 */
    public StoredFile storePdfBytes(Long projectId, Long userId, String fileName, byte[] bytes, Long folderId) {
        if (bytes == null || bytes.length == 0 || !hasPdfMagic(bytes)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "附件不是有效的 PDF 文件");
        }
        long targetFolderId = folderId == null ? 0L : folderId;
        folderService.requireInProject(targetFolderId, projectId);
        long maxBytes = storageProperties.getUploadMaxSizeMb() * 1024 * 1024;
        if (bytes.length > maxBytes) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "文件大小超过 " + storageProperties.getUploadMaxSizeMb() + "MB 限制");
        }
        String checksum = sha256(bytes);
        List<StoredFile> duplicated = fileMapper.selectList(new LambdaQueryWrapper<StoredFile>()
                .eq(StoredFile::getProjectId, projectId)
                .eq(StoredFile::getChecksum, checksum)
                .eq(StoredFile::getFolderId, targetFolderId)
                .eq(StoredFile::getDeleted, 0L)
                .ne(StoredFile::getProcessStatus, "FAILED")
                .last("LIMIT 1"));
        if (!duplicated.isEmpty()) {
            return duplicated.get(0);
        }
        String originalName = sanitizeFileName(
                fileName == null || fileName.isBlank() ? "zotero-attachment.pdf" : fileName);
        if (!originalName.toLowerCase().endsWith(".pdf")) {
            originalName = originalName + ".pdf";
        }
        if (originalName.length() > 255) {
            originalName = originalName.substring(originalName.length() - 255);
        }
        String storageKey = "projects/" + projectId + "/files/"
                + UUID.randomUUID().toString().replace("-", "") + ".pdf";
        StoredFile record = new StoredFile();
        record.setProjectId(projectId);
        record.setFolderId(targetFolderId);
        record.setFileName(originalName);
        record.setFileType("PDF");
        record.setFileSize((long) bytes.length);
        record.setStorageKey(storageKey);
        record.setChecksum(checksum);
        record.setProcessStatus("UPLOADING");
        record.setCreatedBy(userId);
        record.setUpdatedBy(userId);
        fileMapper.insert(record);
        try {
            storageService.store(storageKey, new ByteArrayInputStream(bytes));
        } catch (RuntimeException ex) {
            log.error("外部附件落盘失败 fileId={}", record.getId(), ex);
            updateStatus(record.getId(), "FAILED", "文件保存失败：" + ex.getMessage());
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "文件保存失败");
        }
        updateStatus(record.getId(), "UPLOADED", null);
        return fileMapper.selectById(record.getId());
    }

    public PageResult<FileResponse> list(Long projectId, Long userId, String roleCode,
                                         Long folderId, String keyword, int pageNum, int pageSize) {
        accessGuard.require(projectId, userId, roleCode);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);

        long targetFolderId = folderId == null ? 0L : folderId;
        LambdaQueryWrapper<StoredFile> wrapper = new LambdaQueryWrapper<StoredFile>()
                .eq(StoredFile::getProjectId, projectId)
                .eq(StoredFile::getDeleted, 0L)
                .eq(StoredFile::getFolderId, targetFolderId)
                .orderByDesc(StoredFile::getId);
        // 根目录兜底排除尚未归入“关联文献”目录的历史引用下载文件
        if (targetFolderId == 0L) {
            wrapper.ne(StoredFile::getSource, SOURCE_REFERENCE_DOWNLOAD);
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(StoredFile::getFileName, keyword.trim());
        }

        Page<StoredFile> page = fileMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<FileResponse> records = page.getRecords().stream().map(this::toResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public FileResponse get(Long fileId, Long userId, String roleCode) {
        return toResponse(requireFile(fileId, userId, roleCode));
    }

    public Path downloadPath(Long fileId, Long userId, String roleCode) {
        StoredFile file = requireFile(fileId, userId, roleCode);
        if (!storageService.exists(file.getStorageKey())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文件已不存在，请重新上传");
        }
        return storageService.resolve(file.getStorageKey());
    }

    public StoredFile requireFile(Long fileId, Long userId, String roleCode) {
        StoredFile file = fileMapper.selectById(fileId);
        if (file == null || (file.getDeleted() != null && file.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文件不存在或已删除");
        }
        accessGuard.require(file.getProjectId(), userId, roleCode);
        return file;
    }

    public void delete(Long fileId, Long userId, String roleCode) {
        StoredFile file = requireFile(fileId, userId, roleCode);
        ensureNotReferenceDownloadFile(file, "删除");
        cancelActiveTasks(fileId, userId);

        StoredFile patch = new StoredFile();
        patch.setId(fileId);
        patch.setDeleted(fileId);
        patch.setUpdatedBy(userId);
        fileMapper.updateById(patch);
        storageService.delete(file.getStorageKey());
        log.info("文件已删除 fileId={} userId={}", fileId, userId);
    }

    public FileResponse move(Long fileId, Long folderId, Long userId, String roleCode) {
        StoredFile file = requireFile(fileId, userId, roleCode);
        ensureNotReferenceDownloadFile(file, "移动");
        folderService.requireInProject(folderId, file.getProjectId());

        StoredFile patch = new StoredFile();
        patch.setId(fileId);
        patch.setFolderId(folderId == null ? 0L : folderId);
        patch.setUpdatedBy(userId);
        fileMapper.updateById(patch);
        return toResponse(fileMapper.selectById(fileId));
    }

    public TaskRecord retry(Long fileId, Long userId, String roleCode) {
        requireFile(fileId, userId, roleCode);
        TaskRecord task = taskService.findLatestParseTask(fileId);
        if (task == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "未找到可重试的解析任务");
        }
        taskService.retry(task.getId(), userId);
        updateStatus(fileId, "UPLOADED", null);
        return taskService.findLatestParseTask(fileId);
    }

    /**
     * 用户主动重新解析：不看历史任务状态，直接投递一个新的解析任务。
     * 重解析会先软删旧的页与分块，再写入新数据（唯一索引含 deleted，按行删除不会冲突）。
     */
    public TaskRecord reparse(Long fileId, Long userId, String roleCode) {
        StoredFile file = requireFile(fileId, userId, roleCode);
        TaskRecord task = taskService.createParseTask(file.getProjectId(), userId, fileId, true);
        updateStatus(fileId, "UPLOADED", null);
        log.info("用户触发重新解析 fileId={} taskId={}", fileId, task.getId());
        return task;
    }

    private void ensureNotReferenceDownloadFile(StoredFile file, String action) {
        if (SOURCE_REFERENCE_DOWNLOAD.equals(file.getSource())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "引用论文下载文件由引用论文模块管理，不支持在文件列表中" + action);
        }
    }

    private void cancelActiveTasks(Long fileId, Long userId) {
        TaskRecord task = taskService.findLatestParseTask(fileId);
        if (task == null) {
            return;
        }
        if ("PENDING".equals(task.getStatus()) || "RUNNING".equals(task.getStatus())) {
            taskService.cancel(task.getId(), userId);
        }
    }

    private void updateStatus(Long fileId, String status, String errorMessage) {
        fileMapper.update(null, new UpdateWrapper<StoredFile>()
                .eq("id", fileId)
                .set("process_status", status)
                .set("error_message", errorMessage));
    }

    private boolean hasPdfMagic(byte[] bytes) {
        if (bytes.length < PDF_MAGIC.length) {
            return false;
        }
        for (int i = 0; i < PDF_MAGIC.length; i++) {
            if (bytes[i] != PDF_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    /** DOCX 是 ZIP 容器，检查 PK\\x03\\x04 魔术字节 */
    private boolean hasZipMagic(byte[] bytes) {
        return bytes.length >= ZIP_MAGIC.length
                && bytes[0] == ZIP_MAGIC[0] && bytes[1] == ZIP_MAGIC[1]
                && bytes[2] == ZIP_MAGIC[2] && bytes[3] == ZIP_MAGIC[3];
    }

    private String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private String sanitizeFileName(String original) {
        if (original == null || original.isBlank()) {
            return "未命名.pdf";
        }
        String name = original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    private FileResponse toResponse(StoredFile file) {
        return new FileResponse(file.getId(), file.getProjectId(), file.getFolderId(), file.getFileName(),
                file.getFileType(), file.getFileSize(), file.getProcessStatus(), file.getSource(),
                file.getPageCount(), file.getErrorMessage(), file.getCreatedAt());
    }
}
