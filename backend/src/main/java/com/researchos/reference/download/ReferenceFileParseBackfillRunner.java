package com.researchos.reference.download;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动时回填历史引用论文 PDF 的解析任务：
 * 把已下载但尚未经过文献解析的引用论文 PDF 纳入与上传 PDF 相同的解析流程，
 * 解析完成后即可在线阅读、构建知识图谱与分析报告。
 * 已有解析任务（完成/进行中/失败）的文件跳过，失败文件由用户在文件列表重试。
 */
@Component
public class ReferenceFileParseBackfillRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ReferenceFileParseBackfillRunner.class);

    private final FileMapper fileMapper;
    private final TaskService taskService;
    private final StorageService storageService;
    private final ReferenceDownloadProperties properties;

    public ReferenceFileParseBackfillRunner(FileMapper fileMapper, TaskService taskService,
                                            StorageService storageService,
                                            ReferenceDownloadProperties properties) {
        this.fileMapper = fileMapper;
        this.taskService = taskService;
        this.storageService = storageService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isParseBackfillEnabled()) {
            return;
        }
        try {
            List<StoredFile> files = fileMapper.selectList(new LambdaQueryWrapper<StoredFile>()
                    .eq(StoredFile::getSource, ReferenceDownloadService.SOURCE_REFERENCE_DOWNLOAD)
                    .eq(StoredFile::getDeleted, 0L)
                    .orderByAsc(StoredFile::getId));
            if (files == null || files.isEmpty()) {
                return;
            }
            int queued = 0;
            int skipped = 0;
            for (StoredFile file : files) {
                try {
                    if (file.getId() == null || file.getProjectId() == null
                            || file.getStorageKey() == null || file.getStorageKey().isBlank()
                            || !storageService.exists(file.getStorageKey())) {
                        skipped++;
                        continue;
                    }
                    TaskRecord latest = taskService.findLatestParseTask(file.getId());
                    if (latest != null) {
                        skipped++;
                        continue;
                    }
                    Long userId = file.getCreatedBy() != null ? file.getCreatedBy() : file.getUpdatedBy();
                    if (userId == null) {
                        skipped++;
                        continue;
                    }
                    StoredFile patch = new StoredFile();
                    patch.setId(file.getId());
                    patch.setProcessStatus("UPLOADED");
                    patch.setErrorMessage(null);
                    fileMapper.updateById(patch);
                    taskService.createParseTask(file.getProjectId(), userId, file.getId());
                    queued++;
                } catch (RuntimeException ex) {
                    skipped++;
                    log.warn("历史引用论文解析任务回填跳过 fileId={} error={}",
                            file.getId(), ex.getMessage());
                }
            }
            log.info("历史引用论文解析任务回填完成 total={} queued={} skipped={}",
                    files.size(), queued, skipped);
        } catch (RuntimeException ex) {
            log.warn("历史引用论文解析任务回填失败：{}", ex.getMessage());
        }
    }
}
