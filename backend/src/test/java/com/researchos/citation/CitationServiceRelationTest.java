package com.researchos.citation;

import com.researchos.citation.CitationService.ModelCitation;
import com.researchos.conversation.Citation;
import com.researchos.conversation.dto.CitationResponse;
import com.researchos.conversation.mapper.CitationMapper;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.retrieval.dto.RetrievalItem;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 关系引用校验：项目隔离、审核状态、引文溯源、paper_id 解析与关系回填。
 */
class CitationServiceRelationTest {

    private final CitationMapper citationMapper = mock(CitationMapper.class);
    private final PaperChunkMapper chunkMapper = mock(PaperChunkMapper.class);
    private final PaperMapper paperMapper = mock(PaperMapper.class);
    private final ProjectPaperMapper projectPaperMapper = mock(ProjectPaperMapper.class);
    private final KnowledgeRelationMapper relationMapper = mock(KnowledgeRelationMapper.class);
    private final KnowledgeSourceMapper sourceMapper = mock(KnowledgeSourceMapper.class);
    private final CitationService service = new CitationService(citationMapper, chunkMapper,
            paperMapper, projectPaperMapper, relationMapper, sourceMapper, null);

    @Test
    void shouldPersistApprovedRelationCitation() {
        when(relationMapper.selectById(7L)).thenReturn(relation(10L, "APPROVED", 3L));
        when(sourceMapper.selectList(any())).thenReturn(List.of());
        when(paperMapper.selectById(3L)).thenReturn(paper(3L, "论文A"));

        List<CitationResponse> result = service.validateAndSave(100L, 10L,
                List.of(new ModelCitation(null, 7L, "关系证据原文")), List.of());

        assertThat(result).hasSize(1);
        assertThat(result.get(0).evidenceType()).isEqualTo("RELATION");
        assertThat(result.get(0).relationId()).isEqualTo(7L);
        assertThat(result.get(0).paperId()).isEqualTo(3L);
        ArgumentCaptor<Citation> captor = ArgumentCaptor.forClass(Citation.class);
        verify(citationMapper).insert(captor.capture());
        assertThat(captor.getValue().getRelationId()).isEqualTo(7L);
        assertThat(captor.getValue().getEvidenceType()).isEqualTo("RELATION");
        assertThat(captor.getValue().getChunkId()).isNull();
    }

    @Test
    void shouldRejectRelationFromAnotherProject() {
        when(relationMapper.selectById(7L)).thenReturn(relation(99L, "APPROVED", 3L));

        List<CitationResponse> result = service.validateAndSave(100L, 10L,
                List.of(new ModelCitation(null, 7L, "关系证据原文")), List.of());

        assertThat(result).isEmpty();
    }

    @Test
    void shouldRejectPendingRelation() {
        when(relationMapper.selectById(7L)).thenReturn(relation(10L, "PENDING", 3L));

        List<CitationResponse> result = service.validateAndSave(100L, 10L,
                List.of(new ModelCitation(null, 7L, "关系证据原文")), List.of());

        assertThat(result).isEmpty();
    }

    @Test
    void shouldRejectQuoteNotInEvidence() {
        when(relationMapper.selectById(7L)).thenReturn(relation(10L, "APPROVED", 3L));
        when(sourceMapper.selectList(any())).thenReturn(List.of());

        List<CitationResponse> result = service.validateAndSave(100L, 10L,
                List.of(new ModelCitation(null, 7L, "完全不同的引文")), List.of());

        assertThat(result).isEmpty();
    }

    @Test
    void shouldResolvePaperFromRelationEvidence() {
        KnowledgeRelation relation = relation(10L, "APPROVED", null);
        relation.setEvidenceText(null);
        when(relationMapper.selectById(7L)).thenReturn(relation);
        when(sourceMapper.selectList(any())).thenReturn(List.of(source(7L, 3L, 9L, 5, "来源证据")));
        when(paperMapper.selectById(3L)).thenReturn(paper(3L, "论文A"));

        List<CitationResponse> result = service.validateAndSave(100L, 10L,
                List.of(new ModelCitation(null, 7L, "来源证据")), List.of());

        assertThat(result).hasSize(1);
        assertThat(result.get(0).paperId()).isEqualTo(3L);
        assertThat(result.get(0).chunkId()).isNull();
        assertThat(result.get(0).pageNumber()).isEqualTo(5);
    }

    @Test
    void chunkCitationShouldKeepChunkType() {
        PaperChunk chunk = new PaperChunk();
        chunk.setId(9L);
        chunk.setPaperId(3L);
        chunk.setPageNumber(5);
        chunk.setChunkText("原文片段");
        chunk.setDeleted(0L);
        when(chunkMapper.selectById(9L)).thenReturn(chunk);
        when(projectPaperMapper.selectCount(any())).thenReturn(1L);
        when(paperMapper.selectById(3L)).thenReturn(paper(3L, "论文A"));
        RetrievalItem item = new RetrievalItem("CHUNK", 3L, 9L, null, 5, "2.1", null,
                null, "原文片段", 0.8, 0.7, 0.76);

        List<CitationResponse> result = service.validateAndSave(100L, 10L,
                List.of(new ModelCitation(9L, null, "原文片段")), List.of(item));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).evidenceType()).isEqualTo("CHUNK");
        assertThat(result.get(0).relationId()).isNull();
        assertThat(result.get(0).chunkId()).isEqualTo(9L);
    }

    private KnowledgeRelation relation(Long projectId, String reviewStatus, Long paperId) {
        KnowledgeRelation relation = new KnowledgeRelation();
        relation.setId(7L);
        relation.setProjectId(projectId);
        relation.setReviewStatus(reviewStatus);
        relation.setPaperId(paperId);
        relation.setEvidenceText("关系证据原文");
        relation.setEvidencePage(5);
        relation.setEvidenceChunkId(9L);
        relation.setConfidence(BigDecimal.valueOf(0.84));
        relation.setDeleted(0L);
        return relation;
    }

    private Paper paper(Long id, String title) {
        Paper paper = new Paper();
        paper.setId(id);
        paper.setTitle(title);
        paper.setPageCount(20);
        paper.setDeleted(0L);
        return paper;
    }

    private KnowledgeSource source(Long relationId, Long paperId, Long chunkId, int page, String text) {
        KnowledgeSource source = new KnowledgeSource();
        source.setId(11L);
        source.setRelationId(relationId);
        source.setPaperId(paperId);
        source.setChunkId(chunkId);
        source.setPageNumber(page);
        source.setEvidenceText(text);
        source.setDeleted(0L);
        return source;
    }
}
