package com.researchos.reference.download.consistency;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.download.batch.ReferenceDownloadTask;
import com.researchos.reference.download.batch.mapper.ReferenceDownloadTaskMapper;
import com.researchos.reference.dto.ReferenceConsistencyReportResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceDownloadConsistencyServiceTest {

    @TempDir
    Path tempDir;

    @Mock
    private PaperService paperService;
    @Mock
    private ReferencePaperMapper referencePaperMapper;
    @Mock
    private ReferenceDownloadTaskMapper taskMapper;
    @Mock
    private FileMapper fileMapper;
    @Mock
    private StorageService storageService;
    @Mock
    private AuditService auditService;

    private ReferenceDownloadConsistencyService service;
    private final Map<String, Path> storagePaths = new HashMap<>();

    @BeforeEach
    void setUp() throws IOException {
        service = new ReferenceDownloadConsistencyService(paperService, referencePaperMapper, taskMapper,
                fileMapper, storageService, auditService);
        lenient().when(paperService.requireAccessibleInProject(10L, 5L, 2L, "USER")).thenReturn(new Paper());
        lenient().when(taskMapper.selectList(any())).thenReturn(List.of());
        lenient().when(storageService.exists(anyString())).thenAnswer(invocation -> {
            Path path = storagePaths.get(invocation.getArgument(0));
            return path != null && Files.exists(path);
        });
        lenient().when(storageService.resolve(anyString())).thenAnswer(invocation ->
                storagePaths.get(invocation.getArgument(0)));
        lenient().doAnswer(invocation -> {
            String key = invocation.getArgument(0);
            Path path = storagePaths.remove(key);
            if (path != null) {
                Files.deleteIfExists(path);
            }
            return null;
        }).when(storageService).delete(anyString());
    }

    @Test
    void checkReportsConsistentSuccessReferenceWithoutIssues() throws IOException {
        byte[] bytes = pdfBytes("consistent");
        Path path = writeFile("k1.pdf", bytes);
        StoredFile file = fileRecord(20L, "k1", bytes);
        ReferencePaper reference = reference(501L, "SUCCESS", 20L);
        reference.setFilePath("k1");
        storagePaths.put("k1", path);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(reference));
        when(fileMapper.selectList(any())).thenReturn(List.of(file));

        ReferenceConsistencyReportResponse report = service.check(10L, 5L, 2L, "USER");

        assertThat(report.totalReferences()).isEqualTo(1);
        assertThat(report.successReferences()).isEqualTo(1);
        assertThat(report.consistentReferences()).isEqualTo(1);
        assertThat(report.fixedCount()).isZero();
        assertThat(report.repaired()).isFalse();
        assertThat(report.issues()).isEmpty();
        verify(referencePaperMapper, never()).update(any(), any());
        verify(fileMapper, never()).update(any(), any());
    }

    @Test
    void repairMarksReferenceFailedAndCleansFileWhenPhysicalFileMissing() {
        StoredFile file = fileRecord(20L, "missing-key", pdfBytes("missing"));
        ReferencePaper reference = reference(501L, "SUCCESS", 20L);
        reference.setFilePath("missing-key");
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(reference));
        when(fileMapper.selectList(any())).thenReturn(List.of(file));
        when(referencePaperMapper.update(isNull(), any())).thenReturn(1);
        when(fileMapper.update(isNull(), any())).thenReturn(1);

        ReferenceConsistencyReportResponse report = service.repair(10L, 5L, 2L, "USER");

        assertThat(report.fixedCount()).isEqualTo(2);
        assertThat(report.consistentReferences()).isEqualTo(1);
        assertThat(report.issues()).extracting("issueType")
                .contains("MISSING_PHYSICAL_FILE", "ORPHAN_DOWNLOAD_FILE");
        assertThat(report.issues()).allMatch(i -> i.repaired());

        ArgumentCaptor<UpdateWrapper<ReferencePaper>> refCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(referencePaperMapper).update(isNull(), refCaptor.capture());
        assertThat(refCaptor.getValue().getParamNameValuePairs().values())
                .contains("DOWNLOAD_FAILED").containsNull();
        verify(fileMapper).update(isNull(), any());
        verify(auditService).record(eq(2L), eq("REFERENCE_CONSISTENCY_REPAIR"), eq("PAPER"), eq(5L), anyMap());
        assertThat(file.getDeleted()).isEqualTo(20L);
        assertThat(reference.getDownloadStatus()).isEqualTo("DOWNLOAD_FAILED");
        assertThat(reference.getFileId()).isNull();
    }

    @Test
    void repairRemovesCorruptFileAndMarksChecksumMismatch() throws IOException {
        byte[] bytes = pdfBytes("real-content");
        Path path = writeFile("bad.pdf", bytes);
        StoredFile file = fileRecord(21L, "k-bad", bytes);
        file.setChecksum("deadbeef");
        ReferencePaper reference = reference(502L, "SUCCESS", 21L);
        reference.setFilePath("k-bad");
        storagePaths.put("k-bad", path);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(reference));
        when(fileMapper.selectList(any())).thenReturn(List.of(file));
        when(referencePaperMapper.update(isNull(), any())).thenReturn(1);
        when(fileMapper.update(isNull(), any())).thenReturn(1);

        ReferenceConsistencyReportResponse report = service.repair(10L, 5L, 2L, "USER");

        assertThat(report.issues()).extracting("issueType")
                .contains("CHECKSUM_MISMATCH", "ORPHAN_DOWNLOAD_FILE");
        assertThat(report.fixedCount()).isEqualTo(2);
        assertThat(Files.exists(path)).isFalse();
        verify(storageService).delete("k-bad");
        assertThat(file.getDeleted()).isEqualTo(21L);
    }

    @Test
    void repairClearsStaleFieldsAndRecoversStuckDownloading() {
        ReferencePaper stale = reference(503L, "DOWNLOAD_FAILED", 55L);
        stale.setFilePath("projects/10/stale.pdf");
        stale.setFailureReason("网络错误");
        ReferencePaper stuck = reference(504L, "DOWNLOADING", null);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(stale, stuck));
        when(fileMapper.selectList(any())).thenReturn(List.of());
        when(referencePaperMapper.update(isNull(), any())).thenReturn(1);

        ReferenceConsistencyReportResponse report = service.repair(10L, 5L, 2L, "USER");

        assertThat(report.issues()).extracting("issueType")
                .contains("STALE_FILE_REFERENCE", "STUCK_DOWNLOADING");
        assertThat(report.issues()).allMatch(i -> i.repaired());
        assertThat(stale.getDownloadStatus()).isEqualTo("DOWNLOAD_FAILED");
        assertThat(stale.getFailureReason()).isEqualTo("网络错误");
        assertThat(stale.getFileId()).isNull();
        assertThat(stale.getFilePath()).isNull();
        assertThat(stuck.getDownloadStatus()).isEqualTo("PENDING");
        assertThat(stuck.getFailureReason()).isNull();
        verify(referencePaperMapper, org.mockito.Mockito.times(2)).update(isNull(), any());
    }

    @Test
    void mergeDuplicateFilesRepointsReferenceAndDeletesDuplicate() throws IOException {
        byte[] bytes = pdfBytes("duplicate-content");
        Path p1 = writeFile("dup1.pdf", bytes);
        Path p2 = writeFile("dup2.pdf", bytes);
        StoredFile canonical = fileRecord(20L, "dup1", bytes);
        StoredFile duplicate = fileRecord(21L, "dup2", bytes);
        ReferencePaper ref1 = reference(501L, "SUCCESS", 20L);
        ref1.setFilePath("dup1");
        ReferencePaper ref2 = reference(502L, "SUCCESS", 21L);
        ref2.setFilePath("dup2");
        storagePaths.put("dup1", p1);
        storagePaths.put("dup2", p2);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(ref1, ref2));
        when(fileMapper.selectList(any())).thenReturn(List.of(canonical, duplicate));
        when(referencePaperMapper.update(isNull(), any())).thenReturn(1);
        when(fileMapper.update(isNull(), any())).thenReturn(1);

        ReferenceConsistencyReportResponse readOnly = service.check(10L, 5L, 2L, "USER");
        assertThat(readOnly.issues()).extracting("issueType").contains("DUPLICATE_DOWNLOAD_FILE");
        assertThat(readOnly.issues()).allMatch(i -> !i.repaired());

        ReferenceConsistencyReportResponse report = service.repair(10L, 5L, 2L, "USER");

        assertThat(report.issues()).filteredOn(i -> "DUPLICATE_DOWNLOAD_FILE".equals(i.issueType()))
                .singleElement().satisfies(i -> {
                    assertThat(i.repaired()).isTrue();
                    assertThat(i.fileId()).isEqualTo(21L);
                });
        assertThat(ref2.getFileId()).isEqualTo(20L);
        assertThat(ref2.getFilePath()).isEqualTo("dup1");
        assertThat(Files.exists(p2)).isFalse();
        assertThat(Files.exists(p1)).isTrue();
        verify(storageService).delete("dup2");
        assertThat(duplicate.getDeleted()).isEqualTo(21L);
    }

    @Test
    void orphanFileIsReportedAndRemovedWithoutTouchingReferencedFile() throws IOException {
        byte[] i1 = pdfBytes("keep");
        byte[] i2 = pdfBytes("orphan");
        Path keepPath = writeFile("keep.pdf", i1);
        Path orphanPath = writeFile("orphan.pdf", i2);
        StoredFile keep = fileRecord(20L, "keep", i1);
        StoredFile orphan = fileRecord(21L, "orphan", i2);
        orphan.setReferencePaperId(501L);
        ReferencePaper reference = reference(501L, "SUCCESS", 20L);
        reference.setFilePath("keep");
        storagePaths.put("keep", keepPath);
        storagePaths.put("orphan", orphanPath);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(reference));
        when(fileMapper.selectList(any())).thenReturn(List.of(keep, orphan));
        when(fileMapper.update(isNull(), any())).thenReturn(1);

        ReferenceConsistencyReportResponse report = service.repair(10L, 5L, 2L, "USER");

        assertThat(report.issues()).filteredOn(i -> "ORPHAN_DOWNLOAD_FILE".equals(i.issueType()))
                .singleElement().satisfies(i -> {
                    assertThat(i.fileId()).isEqualTo(21L);
                    assertThat(i.repaired()).isTrue();
                });
        assertThat(Files.exists(orphanPath)).isFalse();
        assertThat(Files.exists(keepPath)).isTrue();
        verify(storageService).delete("orphan");
        assertThat(reference.getFileId()).isEqualTo(20L);
    }

    @Test
    void crossProjectFileIsRejectedWithoutDeletingOtherProjectFile() {
        StoredFile foreign = fileRecord(30L, "foreign-key", pdfBytes("foreign"));
        foreign.setProjectId(99L);
        ReferencePaper reference = reference(501L, "SUCCESS", 30L);
        reference.setFilePath("foreign-key");
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(reference));
        when(fileMapper.selectList(any())).thenReturn(List.of());
        when(fileMapper.selectById(30L)).thenReturn(foreign);
        when(referencePaperMapper.update(isNull(), any())).thenReturn(1);

        ReferenceConsistencyReportResponse report = service.repair(10L, 5L, 2L, "USER");

        assertThat(report.issues()).extracting("issueType").contains("CROSS_PROJECT_FILE");
        assertThat(report.issues()).allMatch(i -> i.repaired());
        assertThat(reference.getDownloadStatus()).isEqualTo("DOWNLOAD_FAILED");
        assertThat(reference.getFileId()).isNull();
        verify(fileMapper, never()).update(any(), any());
        verify(storageService, never()).delete(anyString());
    }

    @Test
    void checkIgnoresFilesRelatedOnlyToOtherCorePapers() throws IOException {
        byte[] curBytes = pdfBytes("current-paper");
        byte[] otherBytes = pdfBytes("other-paper");
        StoredFile currentFile = fileRecord(21L, "cur-key", curBytes);
        currentFile.setReferencePaperId(502L);
        StoredFile otherFile = fileRecord(20L, "other-key", otherBytes);
        otherFile.setReferencePaperId(999L);
        ReferencePaper currentRef = reference(502L, "SUCCESS", 21L);
        currentRef.setFilePath("cur-key");
        ReferencePaper otherRef = reference(999L, "SUCCESS", 20L);
        otherRef.setFilePath("other-key");
        storagePaths.put("cur-key", writeFile("cur-check.pdf", curBytes));
        storagePaths.put("other-key", writeFile("other-check.pdf", otherBytes));
        when(referencePaperMapper.selectList(any()))
                .thenReturn(List.of(currentRef), List.of(otherRef, currentRef));
        when(fileMapper.selectList(any())).thenReturn(List.of(otherFile, currentFile));

        ReferenceConsistencyReportResponse report = service.check(10L, 5L, 2L, "USER");

        assertThat(report.totalReferences()).isEqualTo(1);
        assertThat(report.successReferences()).isEqualTo(1);
        assertThat(report.consistentReferences()).isEqualTo(1);
        assertThat(report.issues()).isEmpty();
        verify(fileMapper, never()).update(any(), any());
        verify(storageService, never()).delete(anyString());
    }

    @Test
    void repairRejectedWhileActiveBatchTaskExists() {
        ReferenceDownloadTask task = new ReferenceDownloadTask();
        task.setId(700L);
        task.setTaskStatus("RUNNING");
        when(taskMapper.selectList(any())).thenReturn(List.of(task));

        assertThatThrownBy(() -> service.repair(10L, 5L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("进行中的引用论文下载任务");

        verify(referencePaperMapper, never()).selectList(any());
        verify(fileMapper, never()).selectList(any());
    }

    @Test
    void permissionCheckRejectsBeforeAnyQuery() {
        when(paperService.requireAccessibleInProject(10L, 5L, 2L, "USER"))
                .thenThrow(new BusinessException(com.researchos.common.result.ResultCode.NOT_FOUND, "无权限"));

        assertThatThrownBy(() -> service.check(10L, 5L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权限");
        verify(taskMapper, never()).selectList(any());
        verify(referencePaperMapper, never()).selectList(any());
    }

    private byte[] pdfBytes(String content) {
        return ("%PDF-1.4\n" + content).getBytes(StandardCharsets.US_ASCII);
    }

    private Path writeFile(String name, byte[] bytes) throws IOException {
        Path path = tempDir.resolve(name);
        Files.write(path, bytes);
        return path;
    }

    private StoredFile fileRecord(Long id, String storageKey, byte[] bytes) {
        StoredFile file = new StoredFile();
        file.setId(id);
        file.setProjectId(10L);
        file.setReferencePaperId(501L);
        file.setFileType("PDF");
        file.setSource("REFERENCE_DOWNLOAD");
        file.setStorageKey(storageKey);
        file.setFileName(storageKey + ".pdf");
        file.setFileSize((long) bytes.length);
        file.setChecksum(sha256(bytes));
        file.setVersionType("PUBLISHER");
        file.setDeleted(0L);
        return file;
    }

    private ReferencePaper reference(Long id, String downloadStatus, Long fileId) {
        ReferencePaper reference = new ReferencePaper();
        reference.setId(id);
        reference.setProjectId(10L);
        reference.setCorePaperId(5L);
        reference.setReferenceIndex(1);
        reference.setTitle("Title " + id);
        reference.setMatchStatus("MATCHED");
        reference.setMatchConfidence("HIGH");
        reference.setDownloadStatus(downloadStatus);
        reference.setFileId(fileId);
        reference.setDeleted(0L);
        return reference;
    }

    private String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
