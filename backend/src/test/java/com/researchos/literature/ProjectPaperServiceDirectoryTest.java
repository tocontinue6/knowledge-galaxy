package com.researchos.literature;

import com.researchos.knowledge.KnowledgeExtractionService;
import com.researchos.literature.dto.PaperDirectoryItem;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectCorePaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectPaperServiceDirectoryTest {

    @Mock
    private ProjectPaperMapper projectPaperMapper;
    @Mock
    private PaperMapper paperMapper;
    @Mock
    private ReferencePaperMapper referencePaperMapper;
    @Mock
    private ProjectCorePaperMapper projectCorePaperMapper;
    @Mock
    private ProjectAccessGuard accessGuard;
    @Mock
    private KnowledgeExtractionService knowledgeExtractionService;

    private ProjectPaperService service;

    @BeforeEach
    void setUp() {
        service = new ProjectPaperService(projectPaperMapper, paperMapper, referencePaperMapper,
                projectCorePaperMapper, accessGuard, knowledgeExtractionService);
    }

    @Test
    void nestsDownloadedReferencePapersUnderTheirCorePaperAndHidesThemFromTopLevel() {
        ProjectPaper core1Link = link(101L, 1L);
        ProjectPaper refLink = link(102L, 2L);
        ProjectPaper core2Link = link(103L, 3L);
        when(projectPaperMapper.selectList(any())).thenReturn(List.of(core1Link, refLink, core2Link));
        when(paperMapper.selectList(any())).thenReturn(List.of(
                paper(1L, "Core A", 100L, "COMPLETED"),
                paper(2L, "Reference A", 200L, "COMPLETED"),
                paper(3L, "Core B", 300L, "COMPLETED")));
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(
                reference(1L, 200L, 7, "Reference A"),
                reference(1L, 999L, 8, "Unparsed Reference")));
        when(projectCorePaperMapper.selectList(any())).thenReturn(List.of());

        List<PaperDirectoryItem> result = service.listPaperDirectory(6L, 2L, "USER");

        verify(accessGuard).require(6L, 2L, "USER");
        assertThat(result).extracting(PaperDirectoryItem::paperId).containsExactly(1L, 3L);
        assertThat(result.get(0).title()).isEqualTo("Core A");
        assertThat(result.get(0).references())
                .extracting(item -> item.paperId())
                .containsExactly(2L);
        assertThat(result.get(0).references().get(0).title()).isEqualTo("Reference A");
        assertThat(result.get(1).references()).isEmpty();
    }

    @Test
    void referencePaperWithCoreRoleStaysAtTopLevelWhileOldCoreReferencesRemain() {
        ProjectPaper coreLink = link(101L, 1L);
        ProjectPaper derivedLink = link(102L, 2L);
        when(projectPaperMapper.selectList(any())).thenReturn(List.of(coreLink, derivedLink));
        when(paperMapper.selectList(any())).thenReturn(List.of(
                paper(1L, "Old Core", 100L, "COMPLETED"),
                paper(2L, "Promoted Core", 200L, "COMPLETED")));
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(
                reference(1L, 200L, 7, "Promoted Core")));
        ProjectCorePaper role = new ProjectCorePaper();
        role.setProjectId(6L);
        role.setPaperId(2L);
        role.setIsCurrent(1);
        role.setDeleted(0L);
        when(projectCorePaperMapper.selectList(any())).thenReturn(List.of(role));

        List<PaperDirectoryItem> result = service.listPaperDirectory(6L, 2L, "USER");

        assertThat(result).extracting(PaperDirectoryItem::paperId).containsExactly(1L, 2L);
        assertThat(result.get(0).references()).extracting(item -> item.paperId()).containsExactly(2L);
        assertThat(result.get(1).title()).isEqualTo("Promoted Core");
    }

    private ProjectPaper link(Long id, Long paperId) {
        ProjectPaper link = new ProjectPaper();
        link.setId(id);
        link.setProjectId(6L);
        link.setPaperId(paperId);
        link.setDeleted(0L);
        return link;
    }

    private Paper paper(Long id, String title, Long fileId, String parseStatus) {
        Paper paper = new Paper();
        paper.setId(id);
        paper.setTitle(title);
        paper.setFileId(fileId);
        paper.setParseStatus(parseStatus);
        paper.setDeleted(0L);
        return paper;
    }

    private ReferencePaper reference(Long corePaperId, Long fileId, int referenceIndex, String title) {
        ReferencePaper reference = new ReferencePaper();
        reference.setId(500L + referenceIndex);
        reference.setProjectId(6L);
        reference.setCorePaperId(corePaperId);
        reference.setFileId(fileId);
        reference.setReferenceIndex(referenceIndex);
        reference.setTitle(title);
        reference.setDeleted(0L);
        return reference;
    }
}
