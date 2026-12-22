package com.researchos.reference.analysis;

import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.ModelClient;
import com.researchos.model.PromptTemplates;
import com.researchos.quota.QuotaService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.reference.search.MatchConfidenceEvaluator;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceAnalysisServiceTest {

    @Mock
    private PaperService paperService;
    @Mock
    private PaperMapper paperMapper;
    @Mock
    private PaperSummaryMapper paperSummaryMapper;
    @Mock
    private ReferencePaperMapper referencePaperMapper;
    @Mock
    private TaskService taskService;
    @Mock
    private EffectiveModelResolver modelResolver;
    @Mock
    private PromptTemplates promptTemplates;
    @Mock
    private QuotaService quotaService;
    @Mock
    private AuditService auditService;
    @Mock
    private ModelClient modelClient;

    private ReferenceAnalysisProperties properties;
    private ReferenceAnalysisService service;

    @BeforeEach
    void setUp() {
        properties = new ReferenceAnalysisProperties();
        service = new ReferenceAnalysisService(paperService, paperMapper, paperSummaryMapper,
                referencePaperMapper, taskService, modelResolver, promptTemplates,
                quotaService, auditService, new MatchConfidenceEvaluator(), properties);
    }

    @Test
    void analyzesReferenceWithWeightedScoreAndPersistsResult() {
        TaskRecord task = task();
        Paper paper = paper();
        ReferencePaper reference = reference(101L, "[\"We compare with X as the main baseline.\"]");
        reference.setSearchCandidate("{\"matchedBy\":\"TITLE\",\"titleScore\":1.0,\"authorScore\":1.0,\"yearScore\":1.0}");
        prepareTaskDependencies(task, paper, List.of(reference));
        when(promptTemplates.referenceImportance()).thenReturn("权重：{{WEIGHTS}}，请输出 JSON");
        when(modelClient.complete(anyString(), anyString())).thenReturn(validResponse()
                .replace("\"importanceLevel\":\"NORMAL\"", "\"importanceLevel\":\"CORE\"")
                .replace("\"confidence\":\"LOW\"", "\"confidence\":\"HIGH\""));

        service.execute(task);

        ArgumentCaptor<ReferencePaper> patches = ArgumentCaptor.forClass(ReferencePaper.class);
        verify(referencePaperMapper, atLeastOnce()).updateById(patches.capture());
        List<ReferencePaper> updates = patches.getAllValues();
        ReferencePaper matchPatch = updates.stream()
                .filter(patch -> "MATCHED".equals(patch.getMatchStatus()))
                .findFirst().orElseThrow();
        assertThat(matchPatch.getMatchConfidence()).isEqualTo("HIGH");

        ReferencePaper analysisPatch = updates.stream()
                .filter(patch -> patch.getImportanceLevel() != null)
                .findFirst().orElseThrow();
        assertThat(analysisPatch.getImportanceLevel()).isEqualTo("CORE");
        assertThat(analysisPatch.getImportanceScore()).isEqualByComparingTo(new BigDecimal("85.00"));
        assertThat(analysisPatch.getCitationType()).isEqualTo("方法或模型来源");
        assertThat(analysisPatch.getRecommendationConfidence()).isEqualTo("HIGH");
        assertThat(analysisPatch.getRecommendationReason()).contains("核心方法");
        assertThat(analysisPatch.getAnalysisSnapshot())
                .contains("\"dimensionWeighted\":true")
                .contains("\"modelName\":\"mock-model\"")
                .contains("\"methodModel\":100");

        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(modelClient).complete(systemPrompt.capture(), userPrompt.capture());
        assertThat(systemPrompt.getValue())
                .contains("方法与模型 30%")
                .contains("研究问题 20%")
                .contains("引用作用 20%")
                .contains("实验 15%")
                .contains("内容 15%");
        assertThat(userPrompt.getValue())
                .contains("【核心论文信息】")
                .contains("referenceId=101")
                .contains("We compare with X as the main baseline.");
        verify(quotaService).consume(2L, "REFERENCE_ANALYSIS", 1, "引用文献 AI 重要程度分析");
        verify(taskService, atLeastOnce()).updateProgress(eq(77L), anyInt());
        verify(auditService).record(eq(2L), eq("REFERENCE_ANALYSIS"), eq("PAPER"), eq(5L), anyMap());
    }

    @Test
    void missingCitationContextForcesLowConfidence() {
        TaskRecord task = task();
        Paper paper = paper();
        ReferencePaper reference = reference(101L, "[]");
        prepareTaskDependencies(task, paper, List.of(reference));
        when(promptTemplates.referenceImportance()).thenReturn("权重：{{WEIGHTS}}");
        when(modelClient.complete(anyString(), anyString())).thenReturn(validResponse()
                .replace("\"confidence\":\"LOW\"", "\"confidence\":\"HIGH\""));

        service.execute(task);

        ArgumentCaptor<ReferencePaper> patches = ArgumentCaptor.forClass(ReferencePaper.class);
        verify(referencePaperMapper, atLeastOnce()).updateById(patches.capture());
        ReferencePaper analysisPatch = patches.getAllValues().stream()
                .filter(patch -> patch.getImportanceLevel() != null)
                .findFirst().orElseThrow();
        assertThat(analysisPatch.getRecommendationConfidence()).isEqualTo("LOW");
        assertThat(analysisPatch.getAnalysisSnapshot()).contains("\"citationContextAvailable\":false");
    }

    @Test
    void customWeightsDriveServerSideScoreAndInvalidFieldsFallBack() {
        ReferenceAnalysisProperties.Weights weights = new ReferenceAnalysisProperties.Weights();
        weights.setMethodModel(new BigDecimal("1.00"));
        weights.setResearchQuestion(BigDecimal.ZERO);
        weights.setCitationRole(BigDecimal.ZERO);
        weights.setExperiment(BigDecimal.ZERO);
        weights.setContent(BigDecimal.ZERO);
        properties.setWeights(weights);

        ReferencePaper reference = reference(101L, "[\"context\"]");
        String raw = """
                {"references":[
                  {"referenceId":101,"importanceLevel":"UNKNOWN","score":10,"citationType":"未知类型",
                   "reason":"该文献是本文模型来源。","confidence":"SUPER",
                   "dimensionScores":{"methodModel":90,"researchQuestion":10,"citationRole":10,"experiment":10,"content":10}},
                  {"referenceId":102,"importanceLevel":"CORE","reason":"缺少分数"},
                  {"referenceId":999,"importanceLevel":"CORE","score":90,"citationType":"理论基础","reason":"不在输入清单"}
                ]}
                """;

        Map<Long, ReferenceAnalysisService.Recommendation> result =
                service.parseRecommendations(raw, List.of(reference));

        assertThat(result).containsOnlyKeys(101L);
        ReferenceAnalysisService.Recommendation recommendation = result.get(101L);
        assertThat(recommendation.importanceLevel()).isEqualTo("CORE");
        assertThat(recommendation.score()).isEqualByComparingTo(new BigDecimal("90.00"));
        assertThat(recommendation.citationType()).isEqualTo("一般参考");
        assertThat(recommendation.confidence()).isEqualTo("LOW");
        assertThat(recommendation.dimensionWeighted()).isTrue();
    }

    @Test
    void partialBatchFailureKeepsSuccessfulBatchAndCompletes() {
        properties.setBatchSize(1);
        TaskRecord task = task();
        Paper paper = paper();
        ReferencePaper first = reference(101L, "[\"context A\"]");
        ReferencePaper second = reference(102L, "[\"context B\"]");
        prepareTaskDependencies(task, paper, List.of(first, second));
        when(promptTemplates.referenceImportance()).thenReturn("权重：{{WEIGHTS}}");
        when(modelClient.complete(anyString(), anyString()))
                .thenReturn(validResponse())
                .thenThrow(new BusinessException(ResultCode.MODEL_CALL_FAILED, "provider down"));

        service.execute(task);

        ArgumentCaptor<ReferencePaper> patches = ArgumentCaptor.forClass(ReferencePaper.class);
        verify(referencePaperMapper, atLeastOnce()).updateById(patches.capture());
        List<ReferencePaper> updates = patches.getAllValues();
        assertThat(updates).anyMatch(patch -> Long.valueOf(101L).equals(patch.getId())
                && "NORMAL".equals(patch.getImportanceLevel()));
        assertThat(updates).noneMatch(patch -> Long.valueOf(102L).equals(patch.getId()));
        verify(quotaService, times(2)).consume(2L, "REFERENCE_ANALYSIS", 1, "引用文献 AI 重要程度分析");
        ArgumentCaptor<Map<String, Object>> detail = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq(2L), eq("REFERENCE_ANALYSIS"), eq("PAPER"), eq(5L), detail.capture());
        assertThat(detail.getValue().get("failedBatches")).isEqualTo(1);
        assertThat(detail.getValue().get("succeededBatches")).isEqualTo(1);
        assertThat(detail.getValue().get("analyzedCount")).isEqualTo(1);
    }

    @Test
    void allBatchesFailingThrowsAndLeavesMetadataUntouched() {
        TaskRecord task = task();
        Paper paper = paper();
        ReferencePaper reference = reference(101L, "[\"context\"]");
        prepareTaskDependencies(task, paper, List.of(reference));
        when(promptTemplates.referenceImportance()).thenReturn("权重：{{WEIGHTS}}");
        when(modelClient.complete(anyString(), anyString()))
                .thenThrow(new BusinessException(ResultCode.MODEL_CALL_FAILED, "provider down"));

        assertThatThrownBy(() -> service.execute(task))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("AI 重要程度分析失败");

        verify(referencePaperMapper, never()).updateById(any(ReferencePaper.class));
        verify(quotaService).consume(2L, "REFERENCE_ANALYSIS", 1, "引用文献 AI 重要程度分析");
    }

    @Test
    void requestAnalysisValidatesSelectionAndCreatesTask() {
        TaskRecord task = task();
        ReferencePaper reference = reference(101L, "[\"context\"]");
        when(referencePaperMapper.selectCount(any())).thenReturn(1L);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(reference));
        when(modelResolver.resolveProfileId(2L, null, 10L, null)).thenReturn(null);
        when(taskService.createReferenceAnalysisTask(10L, 2L, 5L, null, List.of(101L))).thenReturn(task);

        TaskRecord result = service.requestAnalysis(10L, 5L, List.of(101L), 2L, "USER");

        assertThat(result.getId()).isEqualTo(77L);
        verify(paperService).requireAccessibleInProject(10L, 5L, 2L, "USER");
        verify(taskService).createReferenceAnalysisTask(10L, 2L, 5L, null, List.of(101L));
        verify(auditService).record(eq(2L), eq("REFERENCE_ANALYSIS_REQUEST"), eq("PAPER"), eq(5L), anyMap());
    }

    @Test
    void requestAnalysisRejectsForeignReferenceId() {
        when(referencePaperMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.requestAnalysis(10L, 5L, List.of(999L), 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不属于当前核心论文");

        verify(taskService, never()).createReferenceAnalysisTask(anyLong(), anyLong(), anyLong(), any(), any());
    }

    @Test
    void requestAnalysisRejectsWhenNoReferencesExist() {
        when(referencePaperMapper.selectList(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.requestAnalysis(10L, 5L, null, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("还没有引用文献");
    }

    private void prepareTaskDependencies(TaskRecord task, Paper paper, List<ReferencePaper> references) {
        when(paperMapper.selectById(5L)).thenReturn(paper);
        when(paperSummaryMapper.selectList(any())).thenReturn(List.of());
        when(referencePaperMapper.selectList(any())).thenReturn(references);
        when(modelResolver.resolveSnapshot(2L, null)).thenReturn(
                new EffectiveModelResolver.ResolvedModel(null, "mock-model", "mock", modelClient,
                        "PLATFORM", 0L, 0L, false));
    }

    private TaskRecord task() {
        TaskRecord task = new TaskRecord();
        task.setId(77L);
        task.setProjectId(10L);
        task.setBusinessId(5L);
        task.setUserId(2L);
        task.setTaskType("REFERENCE_ANALYSIS");
        task.setStatus("RUNNING");
        task.setDeleted(0L);
        return task;
    }

    private Paper paper() {
        Paper paper = new Paper();
        paper.setId(5L);
        paper.setTitle("Core Paper for Reference Analysis");
        paper.setAbstractText("We study anomaly detection and compare with strong baselines.");
        paper.setKeywords("anomaly detection; baseline");
        paper.setDeleted(0L);
        return paper;
    }

    private ReferencePaper reference(Long id, String citationContextJson) {
        ReferencePaper reference = new ReferencePaper();
        reference.setId(id);
        reference.setProjectId(10L);
        reference.setCorePaperId(5L);
        reference.setReferenceIndex(1);
        reference.setTitle("Deep Industrial Image Anomaly Detection");
        reference.setAuthors("[\"Jiaqi Liu\"]");
        reference.setYear(2023);
        reference.setJournal("Machine Intelligence Research");
        reference.setAbstractText("A survey of deep industrial image anomaly detection methods.");
        reference.setCitationContext(citationContextJson);
        reference.setMatchStatus("UNMATCHED");
        reference.setDownloadStatus("PENDING");
        reference.setDeleted(0L);
        return reference;
    }

    private String validResponse() {
        return """
                {"references":[
                  {"referenceId":101,"importanceLevel":"NORMAL","score":70,"citationType":"方法或模型来源",
                   "reason":"该文献是本文核心方法的直接来源与主要对比基线。","confidence":"LOW",
                   "dimensionScores":{"methodModel":100,"researchQuestion":80,"citationRole":90,"experiment":60,"content":80}}
                ]}
                """;
    }
}
