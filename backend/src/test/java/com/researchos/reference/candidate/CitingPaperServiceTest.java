package com.researchos.reference.candidate;

import com.researchos.audit.AuditService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.dto.ReferenceCitingSearchResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.reference.search.AcademicHttpClient;
import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.CandidateMatcher;
import com.researchos.reference.search.OpenAlexClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CitingPaperServiceTest {

    private static final Long PROJECT_ID = 7L;
    private static final Long PAPER_ID = 14L;
    private static final Long USER_ID = 2L;
    private static final String ROLE = "USER";

    @Mock
    private PaperService paperService;
    @Mock
    private OpenAlexClient openAlexClient;
    @Mock
    private ReferencePaperMapper referencePaperMapper;
    @Mock
    private AuditService auditService;

    private CitingPaperService service;

    @BeforeEach
    void setUp() {
        service = new CitingPaperService(paperService, openAlexClient, new CandidateMatcher(),
                referencePaperMapper, auditService);
    }

    @Test
    void doiLookupSuccessThenFetchesCitingWorksAndPersistsCandidates() {
        Paper paper = corePaper("10.1007/s11633-023-1459-z", "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        AcademicWork coreWork = work("W123", "Deep Industrial Image Anomaly Detection",
                "10.1007/s11633-023-1459-z");
        when(openAlexClient.findByDoi("10.1007/s11633-023-1459-z")).thenReturn(Optional.of(coreWork));
        AcademicWork citing = work("W456", "A New Follow-up Study", null);
        citing.setYear(2024);
        when(openAlexClient.findCitingWorks("W123", null, 50))
                .thenReturn(new OpenAlexClient.CitingPage(List.of(citing), null, 1));
        when(referencePaperMapper.selectList(any())).thenReturn(List.of());

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("SUCCESS");
        assertThat(response.totalFetched()).isEqualTo(1);
        assertThat(response.createdCount()).isEqualTo(1);
        assertThat(response.message()).isNull();
        verify(openAlexClient, never()).searchByTitle(anyString(), anyInt());
        verify(referencePaperMapper).insert(any(ReferencePaper.class));
        verify(auditService).record(any(), anyString(), anyString(), any(), any());
    }

    @Test
    void titleLookupSuccessWhenNoDoi() {
        Paper paper = corePaper(null, "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        AcademicWork matched = work("W222", "Deep Industrial Image Anomaly Detection", null);
        when(openAlexClient.searchByTitle("Deep Industrial Image Anomaly Detection", 5)).thenReturn(List.of(matched));
        when(openAlexClient.findCitingWorks("W222", null, 50))
                .thenReturn(new OpenAlexClient.CitingPage(List.of(), null, 0));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("SUCCESS");
        assertThat(response.totalFetched()).isZero();
        verify(openAlexClient, never()).findByDoi(anyString());
    }

    @Test
    void doiNotFoundFallsBackToTitleLookup() {
        Paper paper = corePaper("10.1007/s11633-023-1459-z", "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        when(openAlexClient.findByDoi("10.1007/s11633-023-1459-z")).thenReturn(Optional.empty());
        AcademicWork matched = work("W333", "Deep Industrial Image Anomaly Detection", null);
        when(openAlexClient.searchByTitle("Deep Industrial Image Anomaly Detection", 5)).thenReturn(List.of(matched));
        when(openAlexClient.findCitingWorks("W333", null, 50))
                .thenReturn(new OpenAlexClient.CitingPage(List.of(), null, 0));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("SUCCESS");
        verify(openAlexClient).searchByTitle("Deep Industrial Image Anomaly Detection", 5);
    }

    @Test
    void rateLimitDuringDoiLookupReturnsRateLimitAndDoesNotSearchTitle() {
        Paper paper = corePaper("10.1007/s11633-023-1459-z", "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        when(openAlexClient.findByDoi("10.1007/s11633-023-1459-z"))
                .thenThrow(providerFailure(AcademicHttpClient.FailureType.RATE_LIMIT, 429));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("OPENALEX_RATE_LIMIT");
        assertThat(response.message()).contains("限流");
        verify(openAlexClient, never()).searchByTitle(anyString(), anyInt());
        verify(openAlexClient, never()).findCitingWorks(anyString(), any(), anyInt());
    }

    @Test
    void rateLimitDuringTitleLookupReturnsRateLimitStatus() {
        Paper paper = corePaper(null, "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        when(openAlexClient.searchByTitle("Deep Industrial Image Anomaly Detection", 5))
                .thenThrow(providerFailure(AcademicHttpClient.FailureType.RATE_LIMIT, 429));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("OPENALEX_RATE_LIMIT");
        assertThat(response.message()).isEqualTo("OpenAlex 请求受到限流，请稍后重试");
    }

    @Test
    void networkErrorReturnsNetworkStatus() {
        Paper paper = corePaper(null, "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        when(openAlexClient.searchByTitle("Deep Industrial Image Anomaly Detection", 5))
                .thenThrow(providerFailure(AcademicHttpClient.FailureType.NETWORK_ERROR, 0));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("OPENALEX_NETWORK_ERROR");
        assertThat(response.message()).contains("暂时无法连接 OpenAlex");
    }

    @Test
    void serverErrorReturnsServerStatus() {
        Paper paper = corePaper(null, "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        when(openAlexClient.searchByTitle("Deep Industrial Image Anomaly Detection", 5))
                .thenThrow(providerFailure(AcademicHttpClient.FailureType.SERVER_ERROR, 503));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("OPENALEX_SERVER_ERROR");
        assertThat(response.message()).contains("服务暂时不可用");
    }

    @Test
    void missingDoiAndTitleReturnsMetadataInsufficient() {
        Paper paper = corePaper(null, null);
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("OPENALEX_METADATA_INSUFFICIENT");
        assertThat(response.message()).contains("缺少 DOI 和标题");
        verifyNoInteractions(openAlexClient);
    }

    @Test
    void titlePresentButNoReliableMatchReturnsNotFound() {
        Paper paper = corePaper(null, "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        AcademicWork unrelated = work("W999", "A Completely Different Paper", null);
        unrelated.setAuthors(List.of("Someone Else"));
        unrelated.setYear(2023);
        when(openAlexClient.searchByTitle("Deep Industrial Image Anomaly Detection", 5))
                .thenReturn(List.of(unrelated));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("OPENALEX_NOT_FOUND");
        assertThat(response.message()).contains("未找到");
        verify(openAlexClient, never()).findCitingWorks(anyString(), any(), anyInt());
    }

    @Test
    void multipleSimilarAcceptedCandidatesReturnAmbiguous() {
        Paper paper = corePaper(null, "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        AcademicWork first = work("W101", "Deep Industrial Image Anomaly Detection", "10.1000/a");
        AcademicWork second = work("W102", "Deep Industrial Image Anomaly Detection", "10.1000/b");
        when(openAlexClient.searchByTitle("Deep Industrial Image Anomaly Detection", 5))
                .thenReturn(List.of(first, second));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("OPENALEX_MATCH_AMBIGUOUS");
        assertThat(response.message()).contains("多个相似论文");
        verify(openAlexClient, never()).findCitingWorks(anyString(), any(), anyInt());
    }

    @Test
    void rateLimitDuringCitingFetchReturnsRateLimitStatus() {
        Paper paper = corePaper("10.1007/s11633-023-1459-z", "Deep Industrial Image Anomaly Detection");
        when(paperService.requireAccessibleInProject(PROJECT_ID, PAPER_ID, USER_ID, ROLE)).thenReturn(paper);
        AcademicWork coreWork = work("W123", "Deep Industrial Image Anomaly Detection",
                "10.1007/s11633-023-1459-z");
        when(openAlexClient.findByDoi("10.1007/s11633-023-1459-z")).thenReturn(Optional.of(coreWork));
        when(openAlexClient.findCitingWorks("W123", null, 50))
                .thenThrow(providerFailure(AcademicHttpClient.FailureType.RATE_LIMIT, 429));

        ReferenceCitingSearchResponse response = service.searchCiting(PROJECT_ID, PAPER_ID, USER_ID, ROLE);

        assertThat(response.status()).isEqualTo("OPENALEX_RATE_LIMIT");
        assertThat(response.totalFetched()).isZero();
        assertThat(response.message()).contains("限流");
        verify(referencePaperMapper, never()).insert(any(ReferencePaper.class));
        verify(auditService, never()).record(any(), anyString(), anyString(), any(), any());
    }

    private Paper corePaper(String doi, String title) {
        Paper paper = new Paper();
        paper.setId(PAPER_ID);
        paper.setTitle(title);
        paper.setDoi(doi);
        paper.setAuthors("[\"Jiaqi Liu\"]");
        paper.setPublicationYear(2023);
        paper.setJournal("Machine Intelligence Research");
        return paper;
    }

    private AcademicWork work(String externalId, String title, String doi) {
        AcademicWork work = new AcademicWork();
        work.setSource(OpenAlexClient.PROVIDER);
        work.setExternalId(externalId);
        work.setTitle(title);
        work.setDoi(doi);
        work.setAuthors(List.of("Jiaqi Liu"));
        work.setYear(2023);
        work.setJournal("Machine Intelligence Research");
        return work;
    }

    private AcademicHttpClient.ProviderException providerFailure(AcademicHttpClient.FailureType type, int status) {
        return new AcademicHttpClient.ProviderException(OpenAlexClient.PROVIDER, type, status,
                type == AcademicHttpClient.FailureType.RATE_LIMIT
                        ? "OPENALEX 限流：返回 HTTP 429" : "OPENALEX 请求失败",
                new IOException("simulated failure"));
    }
}
