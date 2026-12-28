package com.researchos.literature.analysis;

import com.researchos.agent.AgentRunService;
import com.researchos.annotation.AnnotationService;
import com.researchos.annotation.dto.AnnotationResponse;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.memory.service.MemoryContextService;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelProperties;
import com.researchos.model.PromptTemplates;
import com.researchos.papergraph.PaperGraphReviewService;
import com.researchos.papergraph.dto.PaperGraphDetailResponse;
import com.researchos.report.AnalysisReport;
import com.researchos.report.AnalysisReportService;
import com.researchos.report.dto.ReportResponse;
import com.researchos.task.TaskService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LiteratureAnalysisServiceTest {

    @Mock
    private PaperMapper paperMapper;
    @Mock
    private PaperChunkMapper paperChunkMapper;
    @Mock
    private PaperSummaryMapper paperSummaryMapper;
    @Mock
    private PaperService paperService;
    @Mock
    private TaskService taskService;
    @Mock
    private ModelClient platformModelClient;
    @Mock
    private PromptTemplates promptTemplates;
    @Mock
    private ModelProperties modelProperties;
    @Mock
    private AnalysisReportService reportService;
    @Mock
    private EffectiveModelResolver modelResolver;
    @Mock
    private MemoryContextService memoryContextService;
    @Mock
    private AgentRunService agentRunService;
    @Mock
    private PaperGraphReviewService paperGraphReviewService;
    @Mock
    private AnnotationService annotationService;

    @Mock
    private com.researchos.crosspaper.CrossPaperReportService crossPaperReportService;

    @InjectMocks
    private LiteratureAnalysisService service;

    @Test
    void generateReport_shouldBuildSinglePaperReportFromGraphAndAnnotations() {
        Paper paper = new Paper();
        paper.setId(1L);
        paper.setTitle("Test Paper");
        paper.setParseStatus("COMPLETED");
        when(paperService.requireAccessibleInProject(10L, 1L, 7L, "USER")).thenReturn(paper);

        PaperGraphDetailResponse graph = new PaperGraphDetailResponse(
                "FORMAL", 10L, 1L, null, 5L, "ACTIVE", 1, 2L, 7L, null,
                "graph-model", false, null, LocalDateTime.of(2026, 12, 21, 12, 0),
                Map.of(), 3, 0, 1,
                List.of(
                        new PaperGraphDetailResponse.NodeItem(1L, null, null, "PAPER",
                                "Test Paper", null, null, null, null, Map.of(), null,
                                false, 0, null),
                        new PaperGraphDetailResponse.NodeItem(2L, 1L, "BACKGROUND", "BOARD",
                                "研究背景", "背景概述", null, null, null, Map.of(), null,
                                false, 0, null),
                        new PaperGraphDetailResponse.NodeItem(3L, 2L, "BACKGROUND", "PROBLEM",
                                "问题一", "问题摘要", "问题内容", "AUTHOR_EXPLICIT", null,
                                Map.of(), null, false, 1, null)),
                List.of(),
                List.of(new PaperGraphDetailResponse.EvidenceItem(20L, 3L, null, "DIRECT",
                        "PARAGRAPH", null, 2, "引言", "原文证据", null, null, false)));
        when(paperGraphReviewService.getFormal(10L, 1L, 7L, "USER")).thenReturn(graph);
        AnnotationResponse annotation = new AnnotationResponse(1L, 1L, 2, "问题内容",
                "我的批注", "YELLOW", "HIGHLIGHT", "LOCAL", "LOCAL_ONLY",
                List.of(), null, List.of(), null, null, null, null, null, null, null, null,
                null, null);
        when(annotationService.list(1L, null, null, null, null, 7L, "USER"))
                .thenReturn(List.of(annotation));

        AnalysisReport saved = new AnalysisReport();
        saved.setId(99L);
        ArgumentCaptor<Object> contentCaptor = ArgumentCaptor.forClass(Object.class);
        when(reportService.saveAuto(eq(7L), eq(10L), eq("PAPER_ANALYSIS"),
                contains("Test Paper"), eq(List.of(1L)), contentCaptor.capture(),
                eq("知识图谱 + 阅读批注")))
                .thenReturn(saved);
        ReportResponse expected = new ReportResponse(99L, 10L, "PAPER_ANALYSIS",
                "《Test Paper》知识图谱与阅读批注报告", List.of(1L), Map.of(), null,
                "ACTIVE", "知识图谱 + 阅读批注", 1, null, null);
        when(reportService.get(99L, 7L)).thenReturn(expected);

        ReportResponse result = service.generateReport(10L, "PAPER_ANALYSIS",
                List.of(1L), 7L, "USER");

        assertThat(result).isEqualTo(expected);
        @SuppressWarnings("unchecked")
        Map<String, Object> content = (Map<String, Object>) contentCaptor.getValue();
        assertThat(content).containsKeys("paperTitle", "researchBackground", "researchMethods",
                "experimentalDesign", "paperConclusions");
        assertThat(content).doesNotContainKeys("graphInfo", "semanticRelations", "annotations");
        Map<?, ?> background = (Map<?, ?>) content.get("researchBackground");
        assertThat(background.get("overview")).isEqualTo("背景概述");
        List<?> points = (List<?>) background.get("points");
        assertThat(points).hasSize(1);
        Map<?, ?> point = (Map<?, ?>) points.get(0);
        assertThat(point.get("title")).isEqualTo("问题一");
        assertThat(point.get("claimNature")).isEqualTo("作者明确陈述");
        assertThat((String) point.get("text")).contains("问题内容");
        assertThat((List<?>) point.get("evidenceItems")).hasSize(1);
        List<?> backgroundAnnotations = (List<?>) background.get("annotations");
        assertThat(backgroundAnnotations).hasSize(1);
        assertThat(((Map<?, ?>) backgroundAnnotations.get(0)).get("quote")).isEqualTo("问题内容");
        assertThat(content).doesNotContainKey("extraAnnotations");
        verifyNoInteractions(modelResolver, platformModelClient, promptTemplates);
    }

    @Test
    void generateReport_shouldRejectSinglePaperWithoutGraph() {
        Paper paper = new Paper();
        paper.setId(1L);
        paper.setTitle("No Graph Paper");
        when(paperService.requireAccessibleInProject(10L, 1L, 7L, "USER")).thenReturn(paper);
        when(paperGraphReviewService.getFormal(10L, 1L, 7L, "USER")).thenReturn(null);
        when(paperGraphReviewService.latestDraft(10L, 1L, 7L, "USER")).thenReturn(null);

        assertThatThrownBy(() -> service.generateReport(10L, "PAPER_ANALYSIS",
                List.of(1L), 7L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未生成知识图谱");
    }

    @Test
    void generateReport_shouldRejectCompareWithLessThanTwoPapers() {
        assertThatThrownBy(() -> service.generateReport(10L, "PAPER_COMPARE",
                List.of(1L), 7L, "USER"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getResultCode())
                .isEqualTo(ResultCode.BUSINESS_RULE_VIOLATION);
    }
}
