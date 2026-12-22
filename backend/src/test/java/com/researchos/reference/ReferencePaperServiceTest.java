package com.researchos.reference;

import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.reference.download.CorePaperFolderService;
import com.researchos.reference.dto.ReferenceExtractionResponse;
import com.researchos.reference.grobid.GrobidClient;
import com.researchos.reference.grobid.GrobidModels.GrobidDocument;
import com.researchos.reference.grobid.GrobidModels.GrobidHeader;
import com.researchos.reference.grobid.GrobidModels.GrobidReference;
import com.researchos.reference.grobid.GrobidTeiParser;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferencePaperServiceTest {

    @Mock
    private PaperService paperService;
    @Mock
    private FileMapper fileMapper;
    @Mock
    private StorageService storageService;
    @Mock
    private GrobidClient grobidClient;
    @Mock
    private GrobidTeiParser grobidTeiParser;
    @Mock
    private ReferencePaperMapper referencePaperMapper;
    @Mock
    private TransactionTemplate transactionTemplate;
    @Mock
    private CorePaperFolderService corePaperFolderService;

    @InjectMocks
    private ReferencePaperService service;

    @Test
    void extractPersistsStructuredReferencesAndLinksCorePaper() {
        long projectId = 10L;
        long corePaperId = 5L;
        long userId = 1L;
        Paper paper = new Paper();
        paper.setId(corePaperId);
        paper.setFileId(20L);
        StoredFile file = new StoredFile();
        file.setId(20L);
        file.setProjectId(projectId);
        file.setFileType("PDF");
        file.setStorageKey("projects/10/files/a.pdf");
        file.setDeleted(0L);

        when(paperService.requireAccessibleInProject(projectId, corePaperId, userId, "USER")).thenReturn(paper);
        when(fileMapper.selectById(20L)).thenReturn(file);
        when(corePaperFolderService.ensurePlaced(projectId, paper, file, userId)).thenReturn(file);
        when(storageService.exists("projects/10/files/a.pdf")).thenReturn(true);
        when(storageService.resolve("projects/10/files/a.pdf")).thenReturn(Path.of("a.pdf"));
        when(grobidClient.processFulltextDocument(Path.of("a.pdf"))).thenReturn("<TEI/>");
        GrobidReference parsedRef = new GrobidReference(1, "b0", "Reference Title", List.of("A Author", "B Author"),
                2023, "10.1000/ref", "Journal X", "Raw reference text", List.of("Context sentence [1]"));
        GrobidDocument document = new GrobidDocument(
                new GrobidHeader("Core Paper Title", List.of("C Author"), 2024, "10.1000/core"),
                List.of(parsedRef));
        when(grobidTeiParser.parse("<TEI/>")).thenReturn(document);
        when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });
        ReferencePaper saved = new ReferencePaper();
        saved.setId(100L);
        saved.setProjectId(projectId);
        saved.setCorePaperId(corePaperId);
        saved.setReferenceIndex(1);
        saved.setTeiId("b0");
        saved.setTitle("Reference Title");
        saved.setAuthors("[\"A Author\",\"B Author\"]");
        saved.setYear(2023);
        saved.setDoi("10.1000/ref");
        saved.setJournal("Journal X");
        saved.setReferenceText("Raw reference text");
        saved.setCitationContext("[\"Context sentence [1]\"]");
        saved.setMatchStatus("UNMATCHED");
        saved.setDownloadStatus("PENDING");
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(saved));

        ReferenceExtractionResponse response = service.extract(projectId, corePaperId, userId, "USER");

        verify(paperService).requireAccessibleInProject(projectId, corePaperId, userId, "USER");
        verify(referencePaperMapper).update(any(), any());
        ArgumentCaptor<ReferencePaper> captor = ArgumentCaptor.forClass(ReferencePaper.class);
        verify(referencePaperMapper).insert(captor.capture());
        ReferencePaper inserted = captor.getValue();
        assertThat(inserted.getProjectId()).isEqualTo(projectId);
        assertThat(inserted.getCorePaperId()).isEqualTo(corePaperId);
        assertThat(inserted.getReferenceIndex()).isEqualTo(1);
        assertThat(inserted.getTeiId()).isEqualTo("b0");
        assertThat(inserted.getTitle()).isEqualTo("Reference Title");
        assertThat(inserted.getAuthors()).isEqualTo("[\"A Author\",\"B Author\"]");
        assertThat(inserted.getYear()).isEqualTo(2023);
        assertThat(inserted.getDoi()).isEqualTo("10.1000/ref");
        assertThat(inserted.getJournal()).isEqualTo("Journal X");
        assertThat(inserted.getReferenceText()).isEqualTo("Raw reference text");
        assertThat(inserted.getCitationContext()).isEqualTo("[\"Context sentence [1]\"]");
        assertThat(inserted.getMatchStatus()).isEqualTo("UNMATCHED");
        assertThat(inserted.getDownloadStatus()).isEqualTo("PENDING");
        assertThat(inserted.getCreatedBy()).isEqualTo(userId);
        assertThat(inserted.getDeleted()).isEqualTo(0L);

        assertThat(response.projectId()).isEqualTo(projectId);
        assertThat(response.corePaperId()).isEqualTo(corePaperId);
        assertThat(response.headerTitle()).isEqualTo("Core Paper Title");
        assertThat(response.headerAuthors()).containsExactly("C Author");
        assertThat(response.headerYear()).isEqualTo(2024);
        assertThat(response.headerDoi()).isEqualTo("10.1000/core");
        assertThat(response.referenceCount()).isEqualTo(1);
        assertThat(response.references()).hasSize(1);
        assertThat(response.references().get(0).authors()).containsExactly("A Author", "B Author");
        assertThat(response.references().get(0).citationContexts()).containsExactly("Context sentence [1]");
    }

    @Test
    void listReturnsStoredReferences() {
        long projectId = 10L;
        long corePaperId = 5L;
        Paper paper = new Paper();
        paper.setId(corePaperId);
        when(paperService.requireAccessibleInProject(projectId, corePaperId, 1L, "USER")).thenReturn(paper);
        ReferencePaper entity = new ReferencePaper();
        entity.setId(7L);
        entity.setProjectId(projectId);
        entity.setCorePaperId(corePaperId);
        entity.setReferenceIndex(2);
        entity.setTitle("Stored Title");
        entity.setAuthors("[\"Author One\"]");
        entity.setCitationContext("[]");
        entity.setMatchStatus("UNMATCHED");
        entity.setDownloadStatus("PENDING");
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(entity));

        var result = service.list(projectId, corePaperId, 1L, "USER");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo(7L);
        assertThat(result.get(0).referenceIndex()).isEqualTo(2);
        assertThat(result.get(0).title()).isEqualTo("Stored Title");
        assertThat(result.get(0).authors()).containsExactly("Author One");
        assertThat(result.get(0).citationContexts()).isEmpty();
    }

    @Test
    void readerContextMergesCitationContextsAndAbstractForReferencePaper() {
        long projectId = 10L;
        long paperId = 33L;
        Paper paper = new Paper();
        paper.setId(paperId);
        paper.setFileId(20L);
        when(paperService.requireAccessibleInProject(projectId, paperId, 1L, "USER")).thenReturn(paper);

        ReferencePaper first = new ReferencePaper();
        first.setId(7L);
        first.setCorePaperId(5L);
        first.setReferenceIndex(2);
        first.setTitle("Reference Title");
        first.setAbstractText("  Abstract text  ");
        first.setCitationContext("[\"Context A\",\"Context A\"]");
        ReferencePaper second = new ReferencePaper();
        second.setId(8L);
        second.setCitationContext("[\"Context B\",\" \"]");
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(first, second));

        var result = service.getReaderContext(projectId, paperId, 1L, "USER");

        assertThat(result).isNotNull();
        assertThat(result.referenceId()).isEqualTo(7L);
        assertThat(result.corePaperId()).isEqualTo(5L);
        assertThat(result.referenceIndex()).isEqualTo(2);
        assertThat(result.title()).isEqualTo("Reference Title");
        assertThat(result.abstractText()).isEqualTo("Abstract text");
        assertThat(result.citationContexts()).containsExactly("Context A", "Context B");
    }

    @Test
    void readerContextReturnsNullForUploadedPaperWithoutReferenceRecord() {
        long projectId = 10L;
        long paperId = 9L;
        Paper paper = new Paper();
        paper.setId(paperId);
        paper.setFileId(21L);
        when(paperService.requireAccessibleInProject(projectId, paperId, 1L, "USER")).thenReturn(paper);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of());

        var result = service.getReaderContext(projectId, paperId, 1L, "USER");

        assertThat(result).isNull();
    }
}
