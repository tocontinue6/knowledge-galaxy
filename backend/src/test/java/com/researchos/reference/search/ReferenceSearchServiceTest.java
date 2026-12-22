package com.researchos.reference.search;

import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.dto.ReferenceSearchItemResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.AcademicModels.OaLocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceSearchServiceTest {

    @Mock
    private PaperService paperService;
    @Mock
    private ReferencePaperMapper referencePaperMapper;
    @Mock
    private CrossrefClient crossrefClient;
    @Mock
    private OpenAlexClient openAlexClient;
    @Mock
    private SemanticScholarClient semanticScholarClient;
    @Mock
    private UnpaywallClient unpaywallClient;

    private AcademicSearchProperties properties;
    private ReferenceSearchService service;

    @BeforeEach
    void setUp() {
        properties = new AcademicSearchProperties();
        service = new ReferenceSearchService(paperService, referencePaperMapper, crossrefClient,
                openAlexClient, semanticScholarClient, unpaywallClient, new CandidateMatcher(),
                new MatchConfidenceEvaluator(), properties);
    }

    @Test
    void doiReferenceUsesCrossrefThenOpenAlexAndUnpaywall() {
        ReferencePaper reference = reference("10.1007/s11633-023-1459-z");
        when(referencePaperMapper.selectOne(any())).thenReturn(reference);
        AcademicWork crossrefWork = work(CrossrefClient.PROVIDER, "Deep Industrial Image Anomaly Detection",
                "10.1007/s11633-023-1459-z", List.of("Jiaqi Liu", "Guoyang Xie"), 2023, "Machine Intelligence Research");
        when(crossrefClient.findByDoi("10.1007/s11633-023-1459-z")).thenReturn(java.util.Optional.of(crossrefWork));

        AcademicWork openAlexWork = work(OpenAlexClient.PROVIDER, "Deep Industrial Image Anomaly Detection",
                "10.1007/s11633-023-1459-z", List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research");
        openAlexWork.setExternalId("W123");
        openAlexWork.setAbstractText("OpenAlex abstract");
        openAlexWork.setOaStatus("green");
        openAlexWork.setOaUrl("https://repo.example.com/paper.pdf");
        openAlexWork.setLandingPageUrl("https://repo.example.com/landing");
        openAlexWork.setLocations(List.of(new OaLocation("https://repo.example.com/paper.pdf",
                "https://repo.example.com/landing", "Repository", "repository", "acceptedVersion", null, true, null)));
        when(openAlexClient.findByDoi("10.1007/s11633-023-1459-z")).thenReturn(java.util.Optional.of(openAlexWork));

        when(unpaywallClient.isConfigured()).thenReturn(true);
        AcademicWork unpaywallWork = work(UnpaywallClient.PROVIDER, null, "10.1007/s11633-023-1459-z",
                List.of(), null, null);
        unpaywallWork.setOaStatus("hybrid");
        unpaywallWork.setOaUrl("https://publisher.example.com/paper.pdf");
        when(unpaywallClient.findByDoi("10.1007/s11633-023-1459-z")).thenReturn(java.util.Optional.of(unpaywallWork));

        ReferenceSearchItemResponse result = service.searchOne(10L, 5L, 1L, 2L, "USER");

        assertThat(result.status()).isEqualTo("FOUND");
        assertThat(result.matchStatus()).isEqualTo("MATCHED");
        assertThat(result.matchConfidence()).isEqualTo("HIGH");
        assertThat(result.matchSource()).isEqualTo("CROSSREF");
        assertThat(result.abstractAvailable()).isTrue();
        assertThat(result.openalexId()).isEqualTo("W123");
        assertThat(result.oaStatus()).isEqualTo("green");
        assertThat(result.oaUrl()).isEqualTo("https://repo.example.com/paper.pdf");
        assertThat(reference.getAbstractText()).isEqualTo("OpenAlex abstract");
        assertThat(reference.getMatchStatus()).isEqualTo("MATCHED");
        assertThat(reference.getMatchConfidence()).isEqualTo("HIGH");
        assertThat(reference.getMatchSource()).isEqualTo("CROSSREF");
        assertThat(reference.getOpenalexId()).isEqualTo("W123");
        assertThat(reference.getOaLocations()).contains("repo.example.com");
        assertThat(reference.getSearchCandidate()).contains("DOI").contains("CROSSREF");
        verify(referencePaperMapper).updateById(reference);
        verify(semanticScholarClient, never()).findByDoi(anyString());
    }

    @Test
    void noDoiReferenceFallsBackToSemanticScholar() {
        ReferencePaper reference = reference(null);
        reference.setTitle("Multi-Hierarchical Contrastive Learning");
        reference.setYear(2025);
        reference.setJournal(null);
        when(referencePaperMapper.selectOne(any())).thenReturn(reference);
        when(crossrefClient.searchByTitle(anyString(), anyInt())).thenReturn(List.of());
        when(openAlexClient.searchByTitle(anyString(), anyInt())).thenReturn(List.of());
        AcademicWork s2Work = work(SemanticScholarClient.PROVIDER, "Multi-Hierarchical Contrastive Learning",
                null, List.of("Jiaqi Liu"), 2025, "CVPR");
        s2Work.setExternalId("s2-xyz");
        s2Work.setAbstractText("S2 abstract");
        when(semanticScholarClient.search(anyString(), anyInt())).thenReturn(List.of(s2Work));

        ReferenceSearchItemResponse result = service.searchOne(10L, 5L, 1L, 2L, "USER");

        assertThat(result.status()).isEqualTo("FOUND");
        assertThat(result.matchStatus()).isEqualTo("MATCHED");
        assertThat(result.matchConfidence()).isEqualTo("HIGH");
        assertThat(result.matchSource()).isEqualTo("SEMANTIC_SCHOLAR");
        assertThat(result.semanticScholarId()).isEqualTo("s2-xyz");
        assertThat(reference.getAbstractText()).isEqualTo("S2 abstract");
        assertThat(result.message()).contains("Unpaywall");
        verify(unpaywallClient, never()).findByDoi(anyString());
        verify(referencePaperMapper).updateById(reference);
    }

    @Test
    void providerFailureDoesNotAbortWhenAnotherProviderMatches() {
        ReferencePaper reference = reference("10.1007/s11633-023-1459-z");
        when(referencePaperMapper.selectOne(any())).thenReturn(reference);
        when(crossrefClient.findByDoi(anyString()))
                .thenThrow(new AcademicHttpClient.ProviderException("CROSSREF 返回 HTTP 429"));
        AcademicWork openAlexWork = work(OpenAlexClient.PROVIDER, "Deep Industrial Image Anomaly Detection",
                "10.1007/s11633-023-1459-z", List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research");
        openAlexWork.setExternalId("W999");
        when(openAlexClient.findByDoi("10.1007/s11633-023-1459-z")).thenReturn(java.util.Optional.of(openAlexWork));
        when(unpaywallClient.isConfigured()).thenReturn(false);

        ReferenceSearchItemResponse result = service.searchOne(10L, 5L, 1L, 2L, "USER");

        assertThat(result.status()).isEqualTo("FOUND");
        assertThat(result.matchStatus()).isEqualTo("MATCHED");
        assertThat(result.matchConfidence()).isEqualTo("HIGH");
        assertThat(result.matchSource()).isEqualTo("OPENALEX");
        assertThat(result.message()).contains("CROSSREF").contains("429");
        assertThat(result.oaStatus()).isNull();
        verify(semanticScholarClient, never()).findByDoi(anyString());
    }

    @Test
    void allProvidersFailingReturnsErrorAndKeepsDatabaseUnchanged() {
        ReferencePaper reference = reference("10.1007/s11633-023-1459-z");
        when(referencePaperMapper.selectOne(any())).thenReturn(reference);
        when(crossrefClient.findByDoi(anyString())).thenThrow(new AcademicHttpClient.ProviderException("HTTP 429"));
        when(openAlexClient.findByDoi(anyString())).thenThrow(new AcademicHttpClient.ProviderException("HTTP 503"));
        when(semanticScholarClient.findByDoi(anyString())).thenThrow(new AcademicHttpClient.ProviderException("HTTP 500"));

        ReferenceSearchItemResponse result = service.searchOne(10L, 5L, 1L, 2L, "USER");

        assertThat(result.status()).isEqualTo("ERROR");
        assertThat(result.message()).contains("CROSSREF").contains("OPENALEX").contains("SEMANTIC_SCHOLAR");
        assertThat(reference.getMatchStatus()).isEqualTo("UNMATCHED");
        verify(referencePaperMapper, never()).updateById(any(ReferencePaper.class));
    }

    @Test
    void noCandidateMarksFailedOnlyWhenPreviouslyUnmatched() {
        ReferencePaper reference = reference(null);
        reference.setTitle("A Very Unusual Title That Does Not Exist Anywhere");
        when(referencePaperMapper.selectOne(any())).thenReturn(reference);
        when(crossrefClient.searchByTitle(anyString(), anyInt())).thenReturn(List.of());
        when(openAlexClient.searchByTitle(anyString(), anyInt())).thenReturn(List.of());
        when(semanticScholarClient.search(anyString(), anyInt())).thenReturn(List.of());

        ReferenceSearchItemResponse result = service.searchOne(10L, 5L, 1L, 2L, "USER");

        assertThat(result.status()).isEqualTo("NO_MATCH");
        assertThat(reference.getMatchStatus()).isEqualTo("FAILED");
        assertThat(reference.getMatchConfidence()).isEqualTo("LOW");
        verify(referencePaperMapper).updateById(reference);
    }

    @Test
    void doiMatchWithMismatchedTitleIsMediumCandidate() {
        ReferencePaper reference = reference("10.1007/s11633-023-1459-z");
        reference.setTitle("A Totally Different Survey Title");
        when(referencePaperMapper.selectOne(any())).thenReturn(reference);
        AcademicWork crossrefWork = work(CrossrefClient.PROVIDER, "Deep Industrial Image Anomaly Detection",
                "10.1007/s11633-023-1459-z", List.of("Jiaqi Liu"), 2023, "Machine Intelligence Research");
        when(crossrefClient.findByDoi("10.1007/s11633-023-1459-z")).thenReturn(java.util.Optional.of(crossrefWork));
        when(unpaywallClient.isConfigured()).thenReturn(false);

        ReferenceSearchItemResponse result = service.searchOne(10L, 5L, 1L, 2L, "USER");

        assertThat(result.status()).isEqualTo("FOUND");
        assertThat(result.matchStatus()).isEqualTo("CANDIDATE");
        assertThat(result.matchConfidence()).isEqualTo("MEDIUM");
        assertThat(reference.getMatchStatus()).isEqualTo("CANDIDATE");
        assertThat(reference.getMatchConfidence()).isEqualTo("MEDIUM");
    }

    private ReferencePaper reference(String doi) {
        ReferencePaper reference = new ReferencePaper();
        reference.setId(1L);
        reference.setProjectId(10L);
        reference.setCorePaperId(5L);
        reference.setReferenceIndex(1);
        reference.setTitle("Deep Industrial Image Anomaly Detection");
        reference.setAuthors("[\"Jiaqi Liu\"]");
        reference.setYear(2023);
        reference.setDoi(doi);
        reference.setJournal("Machine Intelligence Research");
        reference.setMatchStatus("UNMATCHED");
        reference.setDownloadStatus("PENDING");
        reference.setDeleted(0L);
        return reference;
    }

    private AcademicWork work(String source, String title, String doi, List<String> authors,
                              Integer year, String journal) {
        AcademicWork work = new AcademicWork();
        work.setSource(source);
        work.setTitle(title);
        work.setDoi(doi);
        work.setAuthors(authors);
        work.setYear(year);
        work.setJournal(journal);
        return work;
    }
}
