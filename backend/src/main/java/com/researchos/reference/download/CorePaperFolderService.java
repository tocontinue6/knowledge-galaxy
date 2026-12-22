package com.researchos.reference.download;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.file.FileFolder;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.mapper.FolderMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.literature.Paper;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 核心论文文件夹组织（方案 §9）：
 * 项目文件夹/核心论文标题/核心论文标题.pdf + 关联文献/引用论文.pdf。
 *
 * 同时同步项目文献页的业务文件夹树：
 * - CORE_PAPER 目录：核心论文文件夹，核心论文 PDF 归属到该目录；
 * - RELATED_LITERATURE 目录：核心论文文件夹下的“关联文献”，引用论文 PDF 归属到该目录。
 *
 * 物理迁移会将原 projects/{projectId}/files/uuid.pdf 复制到核心论文文件夹根目录并更新
 * biz_file.storage_key、folder_id，再清理未被其他记录引用的旧路径；失败时保持原路径不变。
 */
@Service
public class CorePaperFolderService {

    private static final Logger log = LoggerFactory.getLogger(CorePaperFolderService.class);
    private static final int MAX_UNIQUE_SUFFIX = 200;
    private static final int MAX_NAME_LENGTH = 100;
    private static final String PDF_TYPE = "PDF";
    private static final String FOLDER_TYPE_CORE = "CORE_PAPER";
    private static final String FOLDER_TYPE_RELATED = "RELATED_LITERATURE";
    private static final String FOLDER_TYPE_CUSTOM = "CUSTOM";
    private final FileMapper fileMapper;
    private final FolderMapper folderMapper;
    private final ReferencePaperMapper referencePaperMapper;
    private final StorageService storageService;
    private final ConcurrentHashMap<Long, Object> fileLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> folderLocks = new ConcurrentHashMap<>();

    public CorePaperFolderService(FileMapper fileMapper, FolderMapper folderMapper,
                                  ReferencePaperMapper referencePaperMapper, StorageService storageService) {
        this.fileMapper = fileMapper;
        this.folderMapper = folderMapper;
        this.referencePaperMapper = referencePaperMapper;
        this.storageService = storageService;
    }

    /**
     * 同步一篇核心论文的完整目录：创建/复用核心论文目录与关联文献目录，
     * 归位核心论文 PDF，并把历史引用论文 PDF 归入关联文献目录。
     */
    public void syncPaperFolder(Long projectId, Paper paper, Long userId) {
        if (projectId == null || paper == null || paper.getId() == null) {
            return;
        }
        StoredFile file = paper.getFileId() == null ? null : fileMapper.selectById(paper.getFileId());
        if (file == null || (file.getDeleted() != null && file.getDeleted() != 0L)
                || !PDF_TYPE.equalsIgnoreCase(file.getFileType())) {
            return;
        }
        // 引用论文 PDF 解析后仍属于核心论文的“关联文献”，不得当作核心论文迁移到新的核心论文目录
        if (ReferenceDownloadService.SOURCE_REFERENCE_DOWNLOAD.equals(file.getSource())) {
            return;
        }
        CorePaperFolders folders = ensureFolders(projectId, paper, userId);
        if (folders == null) {
            return;
        }
        try {
            ensurePlacedWithFolders(projectId, paper, file, userId, folders);
        } catch (RuntimeException ex) {
            log.warn("核心论文 PDF 归位失败 paperId={} fileId={} error={}", paper.getId(), file.getId(), ex.getMessage());
        }
        try {
            syncReferenceFiles(projectId, paper.getId(), userId, folders.relatedFolderId());
        } catch (RuntimeException ex) {
            log.warn("引用论文文件归入关联文献目录失败 paperId={} error={}", paper.getId(), ex.getMessage());
        }
    }

    /** 按核心论文当前标题确保其原始 PDF 位于核心论文文件夹根目录，返回最新的文件记录。 */
    public StoredFile ensurePlacedForPaper(Long projectId, Paper paper, Long userId) {
        if (projectId == null || paper == null || paper.getFileId() == null) {
            return null;
        }
        StoredFile file = fileMapper.selectById(paper.getFileId());
        if (file == null || (file.getDeleted() != null && file.getDeleted() != 0L)) {
            return file;
        }
        return ensurePlaced(projectId, paper, file, userId);
    }

    /** 按核心论文当前标题确保指定 PDF 文件位于核心论文文件夹根目录，并归属到核心论文目录。 */
    public StoredFile ensurePlaced(Long projectId, Paper paper, StoredFile file, Long userId) {
        if (projectId == null || paper == null || file == null || file.getId() == null) {
            return file;
        }
        if (!PDF_TYPE.equalsIgnoreCase(file.getFileType())) {
            return file;
        }
        CorePaperFolders folders = ensureFolders(projectId, paper, userId);
        if (folders == null) {
            return file;
        }
        return ensurePlacedWithFolders(projectId, paper, file, userId, folders);
    }

    /** 获取（并按需创建）核心论文的“关联文献”业务目录 id，供引用 PDF 入库时设置 folder_id。 */
    public Long ensureRelatedFolder(Long projectId, Paper paper, Long userId) {
        CorePaperFolders folders = ensureFolders(projectId, paper, userId);
        return folders == null ? 0L : folders.relatedFolderId();
    }

    private StoredFile ensurePlacedWithFolders(Long projectId, Paper paper, StoredFile file, Long userId,
                                               CorePaperFolders folders) {
        Object lock = fileLocks.computeIfAbsent(file.getId(), key -> new Object());
        synchronized (lock) {
            try {
                StoredFile latest = fileMapper.selectById(file.getId());
                if (latest != null && latest.getDeleted() != null && latest.getDeleted() != 0L) {
                    return file;
                }
                String oldKey = latest != null && hasText(latest.getStorageKey())
                        ? latest.getStorageKey() : file.getStorageKey();
                Long currentFolderId = latest != null && latest.getFolderId() != null
                        ? latest.getFolderId() : file.getFolderId();
                if (!hasText(oldKey) || !storageService.exists(oldKey)) {
                    log.warn("核心论文原文件不存在，跳过文件夹归位 paperId={} fileId={} storageKey={}",
                            paper.getId(), file.getId(), oldKey);
                    return file;
                }
                file.setStorageKey(oldKey);
                file.setFolderId(currentFolderId);

                String coreFolder = ReferenceDownloadPaths.coreFolderName(paper.getTitle(), paper.getId());
                String coreFileName = ReferenceDownloadPaths.corePaperFileName(paper.getTitle(), paper.getId());
                String directKey = ReferenceDownloadPaths.corePaperStorageKey(projectId, coreFolder, coreFileName, 1);
                boolean sameFolder = Objects.equals(currentFolderId, folders.coreFolderId());
                if (oldKey.equals(directKey)) {
                    if (sameFolder) {
                        return file;
                    }
                    int folderUpdated = fileMapper.update(null, new UpdateWrapper<StoredFile>()
                            .eq("id", file.getId())
                            .set("folder_id", folders.coreFolderId())
                            .set("updated_by", userId));
                    if (folderUpdated > 0) {
                        file.setFolderId(folders.coreFolderId());
                    }
                    return file;
                }

                Path sourcePath = storageService.resolve(oldKey);
                String targetKey = resolveTargetKey(projectId, coreFolder, coreFileName, sourcePath, file.getChecksum());
                if (targetKey == null) {
                    log.warn("核心论文文件夹内同名文件过多，无法归位 paperId={} oldKey={}", paper.getId(), oldKey);
                    return file;
                }
                boolean targetExists = storageService.exists(targetKey);
                if (!targetExists) {
                    try (InputStream input = Files.newInputStream(sourcePath)) {
                        storageService.store(targetKey, input);
                    }
                }
                int affected = fileMapper.update(null, new UpdateWrapper<StoredFile>()
                        .eq("id", file.getId())
                        .eq("storage_key", oldKey)
                        .set("storage_key", targetKey)
                        .set("folder_id", folders.coreFolderId())
                        .set("updated_by", userId));
                if (affected != 1) {
                    if (!targetExists) {
                        deleteQuietly(targetKey);
                    }
                    log.warn("核心论文文件路径更新失败，保持原路径 paperId={} fileId={}", paper.getId(), file.getId());
                    return file;
                }
                file.setStorageKey(targetKey);
                file.setFolderId(folders.coreFolderId());
                cleanupOldPath(oldKey, file.getId());
                log.info("核心论文 PDF 已归位到核心论文文件夹 paperId={} fileId={} folderId={} from={} to={}",
                        paper.getId(), file.getId(), folders.coreFolderId(), oldKey, targetKey);
                return file;
            } catch (IOException | RuntimeException ex) {
                log.warn("核心论文文件夹归位异常，保持原路径 paperId={} fileId={} error={}",
                        paper.getId(), file.getId(), safeMessage(ex));
                return file;
            }
        }
    }

    /** 创建/复用核心论文目录与关联文献目录，幂等且线程内按项目+标题串行。 */
    private CorePaperFolders ensureFolders(Long projectId, Paper paper, Long userId) {
        if (projectId == null || paper == null || paper.getId() == null) {
            return null;
        }
        String coreFolderName = ReferenceDownloadPaths.coreFolderName(paper.getTitle(), paper.getId());
        String lockKey = projectId + ":" + paper.getId() + ":" + coreFolderName;
        Object lock = folderLocks.computeIfAbsent(lockKey, key -> new Object());
        synchronized (lock) {
            try {
                FileFolder core = findSystemFolder(projectId, FOLDER_TYPE_CORE, paper.getId());
                if (core == null) {
                    core = findOrCreateCoreFolder(projectId, paper.getId(), coreFolderName, userId);
                }
                if (core == null) {
                    return null;
                }
                FileFolder related = findSystemFolder(projectId, FOLDER_TYPE_RELATED, paper.getId());
                if (related == null) {
                    related = findOrCreateRelatedFolder(projectId, paper.getId(), core.getId(), userId);
                }
                if (related == null) {
                    return null;
                }
                return new CorePaperFolders(core.getId(), related.getId());
            } catch (RuntimeException ex) {
                log.warn("核心论文业务目录创建失败 projectId={} paperId={} error={}",
                        projectId, paper.getId(), safeMessage(ex));
                return null;
            }
        }
    }

    private FileFolder findSystemFolder(Long projectId, String folderType, Long paperId) {
        return folderMapper.selectOne(new LambdaQueryWrapper<FileFolder>()
                .eq(FileFolder::getProjectId, projectId)
                .eq(FileFolder::getFolderType, folderType)
                .eq(FileFolder::getCorePaperId, paperId)
                .eq(FileFolder::getDeleted, 0L)
                .orderByAsc(FileFolder::getId)
                .last("LIMIT 1"));
    }

    private FileFolder findOrCreateCoreFolder(Long projectId, Long paperId, String baseName, Long userId) {
        String safeBase = truncate(baseName, MAX_NAME_LENGTH);
        for (int suffix = 1; suffix <= MAX_UNIQUE_SUFFIX; suffix++) {
            String name = suffix == 1 ? safeBase : safeBase + " (" + suffix + ")";
            FileFolder existing = findFolderByName(projectId, 0L, name);
            if (existing != null) {
                if (FOLDER_TYPE_CUSTOM.equals(existing.getFolderType())) {
                    return claimFolder(existing, FOLDER_TYPE_CORE, paperId, userId);
                }
                if (FOLDER_TYPE_CORE.equals(existing.getFolderType())
                        && Objects.equals(existing.getCorePaperId(), paperId)) {
                    return existing;
                }
                continue;
            }
            FileFolder created = createFolder(projectId, 0L, name, FOLDER_TYPE_CORE, paperId, userId);
            if (created != null) {
                return created;
            }
        }
        log.warn("无法创建核心论文目录，同名目录过多 projectId={} paperId={} name={}", projectId, paperId, safeBase);
        return null;
    }

    private FileFolder findOrCreateRelatedFolder(Long projectId, Long paperId, Long parentId, Long userId) {
        FileFolder existing = findFolderByName(projectId, parentId, ReferenceDownloadPaths.RELATED_FOLDER);
        if (existing != null) {
            if (FOLDER_TYPE_CUSTOM.equals(existing.getFolderType()) || FOLDER_TYPE_RELATED.equals(existing.getFolderType())) {
                return claimFolder(existing, FOLDER_TYPE_RELATED, paperId, userId);
            }
            log.warn("核心论文目录下已存在非关联文献系统目录 projectId={} parentId={}", projectId, parentId);
            return null;
        }
        return createFolder(projectId, parentId, ReferenceDownloadPaths.RELATED_FOLDER,
                FOLDER_TYPE_RELATED, paperId, userId);
    }

    private FileFolder findFolderByName(Long projectId, Long parentId, String name) {
        return folderMapper.selectOne(new LambdaQueryWrapper<FileFolder>()
                .eq(FileFolder::getProjectId, projectId)
                .eq(FileFolder::getParentId, parentId)
                .eq(FileFolder::getName, name)
                .eq(FileFolder::getDeleted, 0L)
                .orderByAsc(FileFolder::getId)
                .last("LIMIT 1"));
    }

    private FileFolder claimFolder(FileFolder folder, String folderType, Long paperId, Long userId) {
        if (!folderType.equals(folder.getFolderType()) || !Objects.equals(paperId, folder.getCorePaperId())) {
            folderMapper.update(null, new UpdateWrapper<FileFolder>()
                    .eq("id", folder.getId())
                    .set("folder_type", folderType)
                    .set("core_paper_id", paperId)
                    .set("updated_by", userId));
            folder.setFolderType(folderType);
            folder.setCorePaperId(paperId);
            folder.setUpdatedBy(userId);
        }
        return folder;
    }

    private FileFolder createFolder(Long projectId, Long parentId, String name, String folderType,
                                    Long paperId, Long userId) {
        FileFolder folder = new FileFolder();
        folder.setProjectId(projectId);
        folder.setParentId(parentId);
        folder.setName(name);
        folder.setSortOrder(0);
        folder.setFolderType(folderType);
        folder.setCorePaperId(paperId);
        folder.setCreatedBy(userId);
        folder.setUpdatedBy(userId);
        folder.setDeleted(0L);
        try {
            folderMapper.insert(folder);
            log.info("已创建系统目录 projectId={} folderId={} name={} type={} paperId={}",
                    projectId, folder.getId(), name, folderType, paperId);
            return folder;
        } catch (RuntimeException ex) {
            // 并发创建撞唯一索引时回查
            FileFolder existing = findFolderByName(projectId, parentId, name);
            if (existing != null) {
                return existing;
            }
            log.warn("创建系统目录失败 projectId={} name={} type={} error={}",
                    projectId, name, folderType, safeMessage(ex));
            return null;
        }
    }

    /** 把该核心论文已下载的引用论文 PDF 归属到“关联文献”业务目录。 */
    private void syncReferenceFiles(Long projectId, Long corePaperId, Long userId, Long relatedFolderId) {
        if (projectId == null || corePaperId == null || relatedFolderId == null) {
            return;
        }
        List<ReferencePaper> references = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .select(ReferencePaper::getId)
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId));
        if (references == null || references.isEmpty()) {
            return;
        }
        List<Long> referenceIds = references.stream()
                .map(ReferencePaper::getId)
                .filter(Objects::nonNull)
                .toList();
        if (referenceIds.isEmpty()) {
            return;
        }
        int moved = fileMapper.update(null, new UpdateWrapper<StoredFile>()
                .eq("project_id", projectId)
                .eq("source", ReferenceDownloadService.SOURCE_REFERENCE_DOWNLOAD)
                .eq("deleted", 0L)
                .in("reference_paper_id", referenceIds)
                .ne("folder_id", relatedFolderId)
                .set("folder_id", relatedFolderId)
                .set("updated_by", userId));
        if (moved > 0) {
            log.info("引用论文 PDF 已归入关联文献目录 projectId={} corePaperId={} folderId={} count={}",
                    projectId, corePaperId, relatedFolderId, moved);
        }
    }

    private String resolveTargetKey(Long projectId, String coreFolder, String coreFileName,
                                    Path sourcePath, String knownChecksum) {
        for (int suffix = 1; suffix <= MAX_UNIQUE_SUFFIX; suffix++) {
            String candidate = ReferenceDownloadPaths.corePaperStorageKey(projectId, coreFolder, coreFileName, suffix);
            if (!storageService.exists(candidate)) {
                return candidate;
            }
            if (sameContent(sourcePath, candidate, knownChecksum)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean sameContent(Path sourcePath, String targetKey, String knownChecksum) {
        try {
            String sourceHash = hasText(knownChecksum) ? knownChecksum.trim() : sha256(sourcePath);
            Path targetPath = storageService.resolve(targetKey);
            if (!Files.exists(targetPath)) {
                return false;
            }
            return sourceHash.equalsIgnoreCase(sha256(targetPath));
        } catch (IOException ex) {
            return false;
        }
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
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private void cleanupOldPath(String oldKey, Long fileId) {
        try {
            Long otherReferences = fileMapper.selectCount(new LambdaQueryWrapper<StoredFile>()
                    .eq(StoredFile::getStorageKey, oldKey)
                    .eq(StoredFile::getDeleted, 0L)
                    .ne(StoredFile::getId, fileId));
            if (otherReferences == null || otherReferences == 0L) {
                storageService.delete(oldKey);
            }
        } catch (RuntimeException ex) {
            log.warn("清理核心论文旧路径失败 oldKey={} error={}", oldKey, safeMessage(ex));
        }
    }

    private void deleteQuietly(String storageKey) {
        try {
            storageService.delete(storageKey);
        } catch (RuntimeException ex) {
            log.warn("回滚核心论文新路径失败 storageKey={} error={}", storageKey, safeMessage(ex));
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String truncate(String value, int maxChars) {
        if (value == null) {
            return "";
        }
        return value.length() > maxChars ? value.substring(0, maxChars) : value;
    }

    private String safeMessage(Throwable throwable) {
        if (throwable == null) {
            return "未知错误";
        }
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private record CorePaperFolders(Long coreFolderId, Long relatedFolderId) {
    }
}
