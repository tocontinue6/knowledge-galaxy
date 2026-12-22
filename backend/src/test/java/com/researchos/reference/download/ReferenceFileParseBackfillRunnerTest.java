package com.researchos.reference.download;

import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceFileParseBackfillRunnerTest {

    @Mock
    private FileMapper fileMapper;
    @Mock
    private TaskService taskService;
    @Mock
    private StorageService storageService;

    private ReferenceDownloadProperties properties;
    private ReferenceFileParseBackfillRunner runner;

    @BeforeEach
    void setUp() {
        properties = new ReferenceDownloadProperties();
        runner = new ReferenceFileParseBackfillRunner(fileMapper, taskService, storageService, properties);
    }

    @Test
    void queuesParseTaskForLegacyReferenceFileWithoutParseTask() {
        StoredFile file = referenceFile(37L);
        when(fileMapper.selectList(any())).thenReturn(List.of(file));
        when(storageService.exists(file.getStorageKey())).thenReturn(true);
        when(taskService.findLatestParseTask(37L)).thenReturn(null);
        TaskRecord task = new TaskRecord();
        task.setId(91L);
        when(taskService.createParseTask(6L, 2L, 37L)).thenReturn(task);

        runner.run(null);

        verify(taskService).createParseTask(6L, 2L, 37L);
        ArgumentCaptor<StoredFile> captor = ArgumentCaptor.forClass(StoredFile.class);
        verify(fileMapper).updateById(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(37L);
        assertThat(captor.getValue().getProcessStatus()).isEqualTo("UPLOADED");
        assertThat(captor.getValue().getErrorMessage()).isNull();
    }

    @Test
    void skipsFilesWithExistingTaskOrMissingPhysicalFile() {
        StoredFile withTask = referenceFile(38L);
        StoredFile missing = referenceFile(39L);
        missing.setStorageKey("missing.pdf");
        when(fileMapper.selectList(any())).thenReturn(List.of(withTask, missing));
        when(storageService.exists(withTask.getStorageKey())).thenReturn(true);
        when(storageService.exists("missing.pdf")).thenReturn(false);
        TaskRecord existing = new TaskRecord();
        existing.setId(90L);
        existing.setStatus("FAILED");
        when(taskService.findLatestParseTask(38L)).thenReturn(existing);

        runner.run(null);

        verify(taskService, never()).createParseTask(any(), any(), any());
        verify(fileMapper, never()).updateById(any(StoredFile.class));
    }

    @Test
    void doesNothingWhenBackfillDisabled() {
        properties.setParseBackfillEnabled(false);

        runner.run(null);

        verify(fileMapper, never()).selectList(any());
        verify(taskService, never()).createParseTask(any(), any(), any());
    }

    private StoredFile referenceFile(Long id) {
        StoredFile file = new StoredFile();
        file.setId(id);
        file.setProjectId(6L);
        file.setSource("REFERENCE_DOWNLOAD");
        file.setStorageKey("projects/6/core/关联文献/reference-" + id + ".pdf");
        file.setCreatedBy(2L);
        file.setDeleted(0L);
        return file;
    }
}
