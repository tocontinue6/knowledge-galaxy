package com.researchos.insight;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.researchos.audit.AuditService;
import com.researchos.correction.AiCorrectionHistoryService;
import com.researchos.insight.dto.ResearchGapResponse;
import com.researchos.insight.mapper.ResearchGapMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperSummary;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelProperties;
import com.researchos.model.PromptTemplates;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.PaperGraphFormalEvidence;
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.quota.QuotaService;
import com.researchos.researchrelation.ResearchRelationService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 科研空白链路接入单篇论文正式图谱：单篇论文可从正式图谱的局限与未来方向节点生成候选，
 * 但必须降级为当前论文范围内的 HYPOTHESIS / DIRECTION 并限制置信度。
 */
@ExtendWith(MockitoExtension.class)
class ResearchGapServiceTest {

    private static final Long PROJECT_ID = 6L;
    private static final Long PAPER_ID = 11L;
    private static final Long FORMAL_ID = 1L;
    private static final Long USER_ID = 2L;

    @Mock
    private ResearchGapMapper gapMapper;
    @Mock
    private KnowledgeItemMapper knowledgeItemMapper;
    @Mock
    private PaperMapper paperMapper;
    @Mock
    private PaperSummaryMapper paperSummaryMapper;
    @Mock
    private ProjectPaperMapper projectPaperMapper;
    @Mock
    private ProjectAccessGuard accessGuard;
    @Mock
    private ModelClient modelClient;
    @Mock
    private ModelProperties modelProperties;
    @Mock
    private PromptTemplates promptTemplates;
    @Mock
    private AuditService auditService;
    @Mock
    private QuotaService quotaService;
    @Mock
    private AiCorrectionHistoryService correctionHistoryService;
    @Mock
    private PaperGraphFormalMapper paperGraphFormalMapper;
    @Mock
    private PaperGraphFormalNodeMapper paperGraphFormalNodeMapper;
    @Mock
    private PaperGraphFormalEvidenceMapper paperGraphFormalEvidenceMapper;
    @Mock
    private ResearchRelationService researchRelationService;

    private ResearchGapService service;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "unit-test");
        assistant.setCurrentNamespace("unit-test");
        TableInfoHelper.initTableInfo(assistant, ResearchGap.class);
        TableInfoHelper.initTableInfo(assistant, KnowledgeItem.class);
        TableInfoHelper.initTableInfo(assistant, Paper.class);
        TableInfoHelper.initTableInfo(assistant, PaperSummary.class);
        TableInfoHelper.initTableInfo(assistant, ProjectPaper.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphFormal.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphFormalNode.class);
        TableInfoHelper.initTableInfo(assistant, PaperGraphFormalEvidence.class);
    }

    @BeforeEach
    void setUp() {
        service = new ResearchGapService(gapMapper, knowledgeItemMapper, paperMapper,
                paperSummaryMapper, projectPaperMapper, accessGuard, modelClient, modelProperties,
                promptTemplates, auditService, quotaService, correctionHistoryService,
                paperGraphFormalMapper, paperGraphFormalNodeMapper, paperGraphFormalEvidenceMapper,
                researchRelationService);
    }

    @Test
    void analyze_shouldUseFormalPaperGraphLimitationsAndScopeToSinglePaper() {
        ProjectPaper link = new ProjectPaper();
        link.setProjectId(PROJECT_ID);
        link.setPaperId(PAPER_ID);
        link.setDeleted(0L);
        Paper paper = new Paper();
        paper.setId(PAPER_ID);
        paper.setTitle("Deep Industrial Image Anomaly Detection: A Survey");
        paper.setAbstractText("A survey on industrial anomaly detection.");
        paper.setDeleted(0L);

        PaperGraphFormal formal = new PaperGraphFormal();
        formal.setId(FORMAL_ID);
        formal.setProjectId(PROJECT_ID);
        formal.setPaperId(PAPER_ID);
        formal.setRevision(1);
        formal.setStatus("ACTIVE");
        formal.setDeleted(0L);

        PaperGraphFormalNode limitation = new PaperGraphFormalNode();
        limitation.setId(95L);
        limitation.setFormalId(FORMAL_ID);
        limitation.setProjectId(PROJECT_ID);
        limitation.setPaperId(PAPER_ID);
        limitation.setBoard("LIMITATION");
        limitation.setKnowledgeType("LIMITATION");
        limitation.setClaimNature("AUTHOR_EXPLICIT");
        limitation.setTitle("缺乏多领域IAD数据集制约统一模型构建");
        limitation.setSummary("当前论文指出开源数据集多由无异常产品生成，缺少多领域真实产线数据。");
        limitation.setSortOrder(1);
        limitation.setDeleted(0L);

        PaperGraphFormalNode future = new PaperGraphFormalNode();
        future.setId(96L);
        future.setFormalId(FORMAL_ID);
        future.setProjectId(PROJECT_ID);
        future.setPaperId(PAPER_ID);
        future.setBoard("LIMITATION");
        future.setKnowledgeType("FUTURE_DIRECTION");
        future.setClaimNature("AI_ANALYSIS");
        future.setTitle("探索统一IAD模型跨领域泛化");
        future.setContent("需要构建跨领域评测集并验证统一模型在真实产线的泛化能力。");
        future.setSortOrder(2);
        future.setDeleted(0L);

        when(knowledgeItemMapper.selectList(any())).thenReturn(List.of());
        when(projectPaperMapper.selectCount(any())).thenReturn(1L);
        when(projectPaperMapper.selectList(any())).thenReturn(List.of(link));
        when(paperMapper.selectBatchIds(any())).thenReturn(List.of(paper));
        when(paperSummaryMapper.selectList(any())).thenReturn(List.of());
        when(paperGraphFormalMapper.selectList(any())).thenReturn(List.of(formal));
        when(paperGraphFormalNodeMapper.selectList(any())).thenReturn(List.of(limitation, future));
        when(paperGraphFormalEvidenceMapper.selectList(any())).thenReturn(List.of());
        when(researchRelationService.listEffectiveRelationsForReport(any(), any())).thenReturn(List.of());
        when(gapMapper.selectList(any())).thenReturn(List.of());
        when(promptTemplates.researchGap()).thenReturn("researchGaps");
        when(modelProperties.getChatModel()).thenReturn("test-chat-model");
        when(gapMapper.insert(any(ResearchGap.class))).thenAnswer(invocation -> {
            ResearchGap gap = invocation.getArgument(0);
            gap.setId(100L);
            return 1;
        });
        when(modelClient.complete(anyString(), anyString())).thenReturn("""
                {
                  "gaps": [
                    {
                      "title": "当前论文跨领域泛化验证不足",
                      "description": "当前论文指出 IAD 数据集多来源于单一产品，缺少真实跨领域验证。",
                      "gapType": "RESEARCH_GAP",
                      "rationale": "仅基于当前论文（paperId=11）的正式图谱；证据级别：正式图谱节点",
                      "feasibility": "构造多领域真实产线数据集并设置统一模型对照实验。",
                      "potentialValue": "验证跨领域泛化能力。",
                      "confidence": 0.82,
                      "evidence": [
                        {"paperId": 11, "pageNumber": null, "evidenceText": "缺乏多领域IAD数据集制约统一模型构建"}
                      ]
                    },
                    {
                      "title": "当前论文半监督异常样本利用不足",
                      "description": "当前论文指出半监督IAD方法未能有效利用有限异常样本。",
                      "gapType": "HYPOTHESIS",
                      "rationale": "仅基于当前论文（paperId=11）的正式图谱；未推断整个领域。",
                      "feasibility": "设计标签指导与无标签探索结合的损失函数并对比实验。",
                      "potentialValue": "提升有限异常样本场景下的检测性能。",
                      "confidence": 0.74,
                      "evidence": []
                    }
                  ]
                }
                """);

        List<ResearchGapResponse> created = service.analyze(PROJECT_ID, USER_ID, "USER");

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(modelClient).complete(anyString(), promptCaptor.capture());
        String userPrompt = promptCaptor.getValue();
        assertThat(userPrompt)
                .contains("正式论文图谱（四大板块节选")
                .contains("已保存的重要研究关系")
                .contains("paperId=11")
                .contains("缺乏多领域IAD数据集制约统一模型构建")
                .contains("探索统一IAD模型跨领域泛化")
                .contains("[不足与局限][作者明确指出]")
                .contains("[未来研究方向][AI 分析]");

        assertThat(created).hasSize(2);
        assertThat(created).extracting(ResearchGapResponse::gapType)
                .containsOnly("DIRECTION", "HYPOTHESIS");
        assertThat(created).extracting(ResearchGapResponse::confidence)
                .allSatisfy(confidence -> assertThat(confidence)
                        .isLessThanOrEqualTo(new BigDecimal("0.500")));
        assertThat(created).extracting(ResearchGapResponse::origin).containsOnly("AI_INFERENCE");
        assertThat(created.get(0).evidenceNote())
                .contains("本次分析覆盖项目文献 1/1 篇")
                .contains("正式图谱");
        assertThat(created.get(1).evidenceNote()).contains("证据不足");
        assertThat(created.get(0).evidence()).hasSize(1);
        assertThat(created.get(0).evidence().get(0).paperId()).isEqualTo(PAPER_ID);
        assertThat(created.get(0).evidence().get(0).pageNumber()).isNull();
    }

    @Test
    void researchGapPrompt_shouldDescribeFormalGraphEvidenceAndSinglePaperBoundary() {
        PromptTemplates templates = new PromptTemplates();
        assertThat(templates.researchGap())
                .contains("researchGaps")
                .contains("正式论文图谱")
                .contains("已保存的重要研究关系")
                .contains("`origin`")
                .contains("`evidenceNote`")
                .contains("只允许输出 `HYPOTHESIS` 或 `DIRECTION`")
                .contains("不得直接返回空数组")
                .contains("不得表述为整个领域从未研究或领域级空白");
    }
}
