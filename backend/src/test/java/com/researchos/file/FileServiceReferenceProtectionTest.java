package com.researchos.file;

import com.researchos.common.exception.BusinessException;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageProperties;
import com.researchos.file.storage.StorageService;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileServiceReferenceProtectionTest {

    @Mock
    private FileMapper fileMapper;
    @Mock
    private FolderService folderService;
    @Mock
    private TaskService taskService;
    @Mock
    private StorageService storageService;
    @Mock
    private StorageProperties storageProperties;
    @Mock
    private ProjectAccessGuard accessGuard;

    private FileService fileService;
    private StoredFile referenceFile;

    @BeforeEach
    void setUp() {
        fileService = new FileService(fileMapper, folderService, taskService, storageService,
                storageProperties, accessGuard);
        referenceFile = new StoredFile();
        referenceFile.setId(16L);
        referenceFile.setProjectId(10L);
        referenceFile.setFileName("reference.pdf");
        referenceFile.setFileType("PDF");
        referenceFile.setSource("REFERENCE_DOWNLOAD");
        referenceFile.setStorageKey("projects/10/core/关联文献/reference.pdf");
        referenceFile.setDeleted(0L);
        when(fileMapper.selectById(16L)).thenReturn(referenceFile);
    }

    @Test
    void deleteAndMoveStillRejectReferenceDownloadFile() {
        assertThatThrownBy(() -> fileService.delete(16L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("引用论文下载文件由引用论文模块管理");
        assertThatThrownBy(() -> fileService.move(16L, 0L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("引用论文下载文件由引用论文模块管理");

        verify(fileMapper, never()).updateById(any(StoredFile.class));
        verify(storageService, never()).delete(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void retryAndReparseAllowedForReferenceDownloadFile() {
        TaskRecord failedTask = new TaskRecord();
        failedTask.setId(700L);
        failedTask.setStatus("FAILED");
        when(taskService.findLatestParseTask(16L)).thenReturn(failedTask);
        when(taskService.retry(700L, 2L)).thenReturn(null);
        when(taskService.createParseTask(10L, 2L, 16L, true)).thenReturn(failedTask);

        fileService.retry(16L, 2L, "USER");
        TaskRecord reparseTask = fileService.reparse(16L, 2L, "USER");

        verify(taskService).retry(700L, 2L);
        verify(taskService).createParseTask(10L, 2L, 16L, true);
        assertThat(reparseTask.getId()).isEqualTo(700L);
        verify(taskService, never()).cancel(anyLong(), eq(2L));
    }

    @Test
    void downloadOfReferenceDownloadFileRemainsAllowed() {
        Path path = Path.of("projects/10/core/关联文献/reference.pdf");
        when(storageService.exists(referenceFile.getStorageKey())).thenReturn(true);
        when(storageService.resolve(referenceFile.getStorageKey())).thenReturn(path);

        assertThat(fileService.downloadPath(16L, 2L, "USER")).isEqualTo(path);
    }
}
