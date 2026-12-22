package com.researchos.reference.download;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceDownloadServiceTest {

    @Mock
    private PaperService paperService;
    @Mock
    private ReferencePaperMapper referencePaperMapper;
    @Mock
    private FileMapper fileMapper;
    @Mock
    private StorageService storageService;
    @Mock
    private PdfDownloadClient pdfDownloadClient;
    @Mock
    private AuditService auditService;
    @Mock
    private CorePaperFolderService corePaperFolderService;
    @Mock
    private TaskService taskService;

    private ReferenceDownloadService service;
    private ReferencePaper reference;

    @BeforeEach
    void setUp() {
        ReferencePaperService referencePaperService = new ReferencePaperService(
                paperService, fileMapper, storageService, null, null, referencePaperMapper, null,
                corePaperFolderService);
        service = new ReferenceDownloadService(paperService, referencePaperMapper, referencePaperService,
                fileMapper, storageService, pdfDownloadClient, auditService, corePaperFolderService,
                taskService);

        Paper paper = new Paper();
        paper.setId(5L);
        paper.setTitle("Core Paper A/B");
        when(paperService.requireAccessibleInProject(10L, 5L, 2L, "USER")).thenReturn(paper);

        reference = new ReferencePaper();
        reference.setId(501L);
        reference.setProjectId(10L);
        reference.setCorePaperId(5L);
        reference.setReferenceIndex(1);
        reference.setTitle("Cited: A/B? Paper");
        reference.setAuthors("[\"Ann Author\"]");
        reference.setCitationContext("[\"We compare with this baseline.\"]");
        reference.setMatchStatus("MATCHED");
        reference.setMatchConfidence("HIGH");
        reference.setDownloadStatus("PENDING");
        reference.setDeleted(0L);
        when(referencePaperMapper.selectOne(any())).thenReturn(reference);
    }

    @Test
    void downloadsAndPersistsFileRecordOnSuccess() {
        byte[] bytes = "%PDF-1.4 valid test bytes".getBytes(StandardCharsets.US_ASCII);
        PdfDownloadClient.ResolvedPdf resolved = new PdfDownloadClient.ResolvedPdf(
                new PdfDownloadPayload(bytes, "application/pdf", "https://example.org/final.pdf"),
                "OPENALEX", "PUBLISHER", "https://example.org/paper.pdf",
                "https://example.org/final.pdf");
        when(pdfDownloadClient.download(any(ReferencePaper.class))).thenReturn(resolved);
        when(fileMapper.selectList(any())).thenReturn(List.of());
        when(storageService.exists(anyString())).thenReturn(false);
        doAnswer(invocation -> {
            StoredFile record = invocation.getArgument(0);
            record.setId(900L);
            return 1;
        }).when(fileMapper).insert(any(StoredFile.class));
        TaskRecord parseTask = new TaskRecord();
        parseTask.setId(950L);
        when(taskService.createParseTask(10L, 2L, 900L)).thenReturn(parseTask);

        ReferenceDownloadService.DownloadOutcome outcome = service.downloadWithOutcome(10L, 5L, 501L, 2L, "USER");
        ReferencePaperResponse response = outcome.reference();

        assertThat(outcome.sourceUrl()).isEqualTo("https://example.org/paper.pdf");
        assertThat(response.downloadStatus()).isEqualTo("SUCCESS");
        assertThat(response.fileId()).isEqualTo(900L);
        assertThat(response.filePath()).startsWith("projects/10/Core Paper A_B/关联文献/");
        assertThat(response.filePath()).endsWith(".pdf");
        assertThat(response.fileSource()).isEqualTo("OPENALEX");
        assertThat(response.versionType()).isEqualTo("PUBLISHER");
        assertThat(response.failureReason()).isNull();

        ArgumentCaptor<StoredFile> fileCaptor = ArgumentCaptor.forClass(StoredFile.class);
        verify(fileMapper).insert(fileCaptor.capture());
        StoredFile storedFile = fileCaptor.getValue();
        assertThat(storedFile.getProjectId()).isEqualTo(10L);
        assertThat(storedFile.getFolderId()).isEqualTo(0L);
        assertThat(storedFile.getFileName()).endsWith(".pdf");
        assertThat(storedFile.getFileType()).isEqualTo("PDF");
        assertThat(storedFile.getFileSize()).isEqualTo(bytes.length);
        assertThat(storedFile.getStorageKey()).isEqualTo(response.filePath());
        assertThat(storedFile.getChecksum()).isEqualTo(sha256(bytes));
        assertThat(storedFile.getProcessStatus()).isEqualTo("UPLOADED");
        assertThat(storedFile.getSource()).isEqualTo("REFERENCE_DOWNLOAD");
        assertThat(storedFile.getVersionType()).isEqualTo("PUBLISHER");
        assertThat(storedFile.getReferencePaperId()).isEqualTo(501L);
        assertThat(storedFile.getCreatedBy()).isEqualTo(2L);

        verify(storageService).store(eq(response.filePath()), any(InputStream.class));
        verify(auditService).record(eq(2L), eq("REFERENCE_DOWNLOAD"), eq("REFERENCE_PAPER"),
                eq(501L), anyMap());
        verify(taskService).createParseTask(10L, 2L, 900L);
        verify(referencePaperMapper, times(2)).update(isNull(), any());
    }

    @Test
    void noOpenAccessPersistsFailureWithoutCreatingFile() {
        when(pdfDownloadClient.download(any(ReferencePaper.class)))
                .thenThrow(new PdfDownloadException("NO_OPEN_ACCESS", "未找到公开 PDF 全文，仅有详情页或落地页",
                        false, "https://example.org/landing"));

        ReferenceDownloadService.DownloadOutcome outcome = service.downloadWithOutcome(10L, 5L, 501L, 2L, "USER");
        ReferencePaperResponse response = outcome.reference();

        assertThat(outcome.sourceUrl()).isEqualTo("https://example.org/landing");
        assertThat(response.downloadStatus()).isEqualTo("NO_OPEN_ACCESS");
        assertThat(response.failureReason()).contains("详情页");
        assertThat(response.fileId()).isNull();
        assertThat(response.filePath()).isNull();
        verify(storageService, never()).store(anyString(), any(InputStream.class));
        verify(fileMapper, never()).insert(any(StoredFile.class));
        verify(auditService).record(eq(2L), eq("REFERENCE_DOWNLOAD_FAILED"), eq("REFERENCE_PAPER"),
                eq(501L), anyMap());
        ArgumentCaptor<UpdateWrapper<ReferencePaper>> wrappers =
                ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(referencePaperMapper, times(2)).update(isNull(), wrappers.capture());
        assertThat(wrappers.getAllValues().stream()
                .flatMap(wrapper -> wrapper.getParamNameValuePairs().values().stream()))
                .contains("DOWNLOADING", "NO_OPEN_ACCESS");
    }

    @Test
    void subscriptionRequiredStatusIsPreserved() {
        when(pdfDownloadClient.download(any(ReferencePaper.class)))
                .thenThrow(new PdfDownloadException("SUBSCRIPTION_REQUIRED", "来源需要登录或机构订阅", false));

        ReferencePaperResponse response = service.download(10L, 5L, 501L, 2L, "USER");

        assertThat(response.downloadStatus()).isEqualTo("SUBSCRIPTION_REQUIRED");
        assertThat(response.failureReason()).contains("订阅");
    }

    @Test
    void rejectsUnmatchedReferenceBeforeDownloading() {
        reference.setMatchStatus("UNMATCHED");
        reference.setMatchConfidence(null);

        assertThatThrownBy(() -> service.download(10L, 5L, 501L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未完成学术检索匹配");

        verify(pdfDownloadClient, never()).download(any(ReferencePaper.class));
        verify(referencePaperMapper, never()).update(isNull(), any());
        verify(storageService, never()).store(anyString(), any(InputStream.class));
    }

    @Test
    void rejectsLowConfidenceFailedReference() {
        reference.setMatchStatus("FAILED");
        reference.setMatchConfidence("LOW");

        assertThatThrownBy(() -> service.download(10L, 5L, 501L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无可靠匹配候选");

        verify(pdfDownloadClient, never()).download(any(ReferencePaper.class));
    }

    @Test
    void returnsExistingFileWhenAlreadyDownloaded() {
        reference.setDownloadStatus("SUCCESS");
        reference.setFileId(900L);
        StoredFile existing = storedFile(900L, "projects/10/Core/关联文献/existing.pdf", "checksum");
        when(fileMapper.selectById(900L)).thenReturn(existing);
        when(storageService.exists(existing.getStorageKey())).thenReturn(true);

        ReferencePaperResponse response = service.download(10L, 5L, 501L, 2L, "USER");

        assertThat(response.downloadStatus()).isEqualTo("SUCCESS");
        assertThat(response.fileId()).isEqualTo(900L);
        verify(pdfDownloadClient, never()).download(any(ReferencePaper.class));
        verify(referencePaperMapper, never()).update(any(), any());
        verify(storageService, never()).store(anyString(), any(InputStream.class));
    }

    @Test
    void reusesExistingReferenceFileByChecksum() throws Exception {
        byte[] bytes = "%PDF-1.4 dedup content".getBytes(StandardCharsets.US_ASCII);
        String checksum = sha256(bytes);
        StoredFile existing = storedFile(800L, "projects/10/Core/关联文献/Existing.pdf", checksum);
        PdfDownloadClient.ResolvedPdf resolved = new PdfDownloadClient.ResolvedPdf(
                new PdfDownloadPayload(bytes, "application/pdf", "https://example.org/final.pdf"),
                "REPOSITORY", "REPOSITORY", "https://example.org/paper.pdf",
                "https://example.org/final.pdf");
        when(pdfDownloadClient.download(any(ReferencePaper.class))).thenReturn(resolved);
        when(fileMapper.selectList(any())).thenReturn(List.of(existing));
        when(storageService.exists(existing.getStorageKey())).thenReturn(true);

        ReferencePaperResponse response = service.download(10L, 5L, 501L, 2L, "USER");

        assertThat(response.downloadStatus()).isEqualTo("SUCCESS");
        assertThat(response.fileId()).isEqualTo(800L);
        assertThat(response.filePath()).isEqualTo(existing.getStorageKey());
        assertThat(response.versionType()).isEqualTo("REPOSITORY");
        verify(storageService, never()).store(anyString(), any(InputStream.class));
        verify(fileMapper, never()).insert(any(StoredFile.class));
    }

    @Test
    void storageFailureMarksDownloadFailedAndRemovesPartialFile() {
        byte[] bytes = "%PDF-1.4 valid test bytes".getBytes(StandardCharsets.US_ASCII);
        PdfDownloadClient.ResolvedPdf resolved = new PdfDownloadClient.ResolvedPdf(
                new PdfDownloadPayload(bytes, "application/pdf", "https://example.org/final.pdf"),
                "OPENALEX", "PUBLISHER", "https://example.org/paper.pdf",
                "https://example.org/final.pdf");
        when(pdfDownloadClient.download(any(ReferencePaper.class))).thenReturn(resolved);
        when(fileMapper.selectList(any())).thenReturn(List.of());
        when(storageService.exists(anyString())).thenReturn(false);
        doThrow(new BusinessException(ResultCode.FILE_PROCESS_FAILED, "文件保存失败"))
                .when(storageService).store(anyString(), any(InputStream.class));

        ReferencePaperResponse response = service.download(10L, 5L, 501L, 2L, "USER");

        assertThat(response.downloadStatus()).isEqualTo("DOWNLOAD_FAILED");
        assertThat(response.failureReason()).contains("文件保存失败");
        verify(storageService).delete(anyString());
        verify(fileMapper, never()).insert(any(StoredFile.class));
    }

    @Test
    void unsafeUrlFailureIsMappedToDownloadFailed() {
        when(pdfDownloadClient.download(any(ReferencePaper.class)))
                .thenThrow(new UnsafeDownloadUrlException("指向内网地址"));

        ReferencePaperResponse response = service.download(10L, 5L, 501L, 2L, "USER");

        assertThat(response.downloadStatus()).isEqualTo("DOWNLOAD_FAILED");
        assertThat(response.failureReason()).contains("安全策略").contains("内网");
        verify(storageService, never()).store(anyString(), any(InputStream.class));
    }

    @Test
    void upgradeVersionReplacesFileWhenHigherPriorityVersionAvailable() {
        String oldPath = "projects/10/Core Paper A_B/关联文献/old.pdf";
        reference.setDownloadStatus("SUCCESS");
        reference.setFileId(900L);
        reference.setFilePath(oldPath);
        reference.setVersionType("PREPRINT");
        reference.setFileSource("ARXIV");
        byte[] bytes = "%PDF-1.4 upgraded version".getBytes(StandardCharsets.US_ASCII);
        PdfDownloadClient.ResolvedPdf resolved = new PdfDownloadClient.ResolvedPdf(
                new PdfDownloadPayload(bytes, "application/pdf", "https://repo.example.org/final.pdf"),
                "REPOSITORY", "REPOSITORY", "https://repo.example.org/paper.pdf",
                "https://repo.example.org/final.pdf");
        when(pdfDownloadClient.download(any(ReferencePaper.class))).thenReturn(resolved);
        when(fileMapper.selectList(any())).thenReturn(List.of());
        when(referencePaperMapper.selectList(any())).thenReturn(List.of());
        when(fileMapper.selectById(900L)).thenReturn(storedFile(900L, oldPath, "old-checksum"));
        when(storageService.exists(anyString())).thenAnswer(invocation -> oldPath.equals(invocation.getArgument(0)));
        doAnswer(invocation -> {
            StoredFile record = invocation.getArgument(0);
            record.setId(901L);
            return 1;
        }).when(fileMapper).insert(any(StoredFile.class));

        ReferenceDownloadService.DownloadOutcome outcome = service.upgradeVersion(10L, 5L, 501L, 2L, "USER");

        assertThat(outcome.sourceUrl()).isEqualTo("https://repo.example.org/paper.pdf");
        assertThat(outcome.reference().downloadStatus()).isEqualTo("SUCCESS");
        assertThat(outcome.reference().fileId()).isEqualTo(901L);
        assertThat(outcome.reference().versionType()).isEqualTo("REPOSITORY");
        assertThat(outcome.reference().fileSource()).isEqualTo("REPOSITORY");
        assertThat(reference.getVersionType()).isEqualTo("REPOSITORY");
        assertThat(reference.getFileId()).isEqualTo(901L);
        verify(storageService).store(anyString(), any(InputStream.class));
        verify(storageService).delete(oldPath);
        verify(fileMapper).update(isNull(), any());
        verify(auditService).record(eq(2L), eq("REFERENCE_VERSION_UPGRADE"), eq("REFERENCE_PAPER"),
                eq(501L), anyMap());
    }

    @Test
    void upgradeVersionKeepsExistingFileWhenNoHigherPriorityVersion() {
        reference.setDownloadStatus("SUCCESS");
        reference.setFileId(900L);
        reference.setFilePath("projects/10/Core/old.pdf");
        reference.setVersionType("PREPRINT");
        byte[] bytes = "%PDF-1.4 same priority".getBytes(StandardCharsets.US_ASCII);
        PdfDownloadClient.ResolvedPdf resolved = new PdfDownloadClient.ResolvedPdf(
                new PdfDownloadPayload(bytes, "application/pdf", "https://repo.example.org/final.pdf"),
                "ARXIV", "PREPRINT", "https://arxiv.org/paper.pdf", "https://arxiv.org/final.pdf");
        when(pdfDownloadClient.download(any(ReferencePaper.class))).thenReturn(resolved);

        assertThatThrownBy(() -> service.upgradeVersion(10L, 5L, 501L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("优先级更高");

        assertThat(reference.getDownloadStatus()).isEqualTo("SUCCESS");
        assertThat(reference.getFileId()).isEqualTo(900L);
        assertThat(reference.getVersionType()).isEqualTo("PREPRINT");
        verify(storageService, never()).store(anyString(), any(InputStream.class));
        verify(referencePaperMapper, never()).update(isNull(), any());
    }

    @Test
    void upgradeVersionRejectsPublisherVersionWithoutFetching() {
        reference.setDownloadStatus("SUCCESS");
        reference.setFileId(900L);
        reference.setVersionType("PUBLISHER");

        assertThatThrownBy(() -> service.upgradeVersion(10L, 5L, 501L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("最高优先级版本");

        verify(pdfDownloadClient, never()).download(any(ReferencePaper.class));
        verify(storageService, never()).store(anyString(), any(InputStream.class));
        verify(referencePaperMapper, never()).update(isNull(), any());
    }

    @Test
    void upgradeVersionFailureKeepsExistingSuccessFile() {
        reference.setDownloadStatus("SUCCESS");
        reference.setFileId(900L);
        reference.setVersionType("REPOSITORY");
        when(pdfDownloadClient.download(any(ReferencePaper.class)))
                .thenThrow(new PdfDownloadException("SUBSCRIPTION_REQUIRED", "来源需要订阅", false));

        assertThatThrownBy(() -> service.upgradeVersion(10L, 5L, 501L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未找到更高优先级版本");

        assertThat(reference.getDownloadStatus()).isEqualTo("SUCCESS");
        assertThat(reference.getFileId()).isEqualTo(900L);
        assertThat(reference.getVersionType()).isEqualTo("REPOSITORY");
        verify(storageService, never()).store(anyString(), any(InputStream.class));
        verify(referencePaperMapper, never()).update(isNull(), any());
    }

    private StoredFile storedFile(Long id, String storageKey, String checksum) {
        StoredFile file = new StoredFile();
        file.setId(id);
        file.setProjectId(10L);
        file.setStorageKey(storageKey);
        file.setChecksum(checksum);
        file.setSource("REFERENCE_DOWNLOAD");
        file.setDeleted(0L);
        return file;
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
