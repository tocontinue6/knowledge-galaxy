package com.researchos.model;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 提示词模板加载：模板外置到 resources/prompts，便于评审与迭代，不把长提示词写进代码。
 */
@Component
public class PromptTemplates {

    private final String summaryTemplate;
    private final String compareTemplate;
    private final String knowledgeTemplate;
    private final String qaTemplate;
    private final String researchGapTemplate;
    private final String selectionTemplate;
    private final String paperFulltextQaTemplate;
    private final String citationIntentTemplate;
    private final String translateTemplate;
    private final String plannerTemplate;
    private final String taskClassifierTemplate;
    private final String paperGraphUnderstandTemplate;
    private final String paperGraphBackgroundTemplate;
    private final String paperGraphMethodTemplate;
    private final String paperGraphExperimentTemplate;
    private final String paperGraphLimitationTemplate;
    private final String paperGraphAssembleTemplate;
    private final String paperGraphRelationsTemplate;
    private final String paperGraphValidateTemplate;
    private final String paperMainlineTemplate;
    private final String projectGraphResolveTemplate;
    private final String projectGraphRelationsTemplate;
    private final String crossPaperMatchTemplate;
    private final String crossPaperCompareTemplate;
    private final String crossPaperReportTemplate;
    private final String candidateScreeningTemplate;
    private final String paperBasicExtractionTemplate;
    private final String paperRelationAnalysisTemplate;

    public PromptTemplates() {
        this.summaryTemplate = load("prompts/literature-summary.md");
        this.compareTemplate = load("prompts/compare.md");
        this.knowledgeTemplate = load("prompts/knowledge-extract.md");
        this.qaTemplate = load("prompts/qa-system.md");
        this.researchGapTemplate = load("prompts/research-gap.md");
        this.selectionTemplate = load("prompts/paper-selection.md");
        this.paperFulltextQaTemplate = load("prompts/paper-fulltext-qa.md");
        this.citationIntentTemplate = load("prompts/citation-intent.md");
        this.translateTemplate = load("prompts/paper-translate.md");
        this.plannerTemplate = load("prompts/agent-planner.md");
        this.taskClassifierTemplate = load("prompts/agent-task-classifier.md");
        this.paperGraphUnderstandTemplate = load("prompts/paper-graph-understand.md");
        this.paperGraphBackgroundTemplate = load("prompts/paper-graph-background.md");
        this.paperGraphMethodTemplate = load("prompts/paper-graph-method.md");
        this.paperGraphExperimentTemplate = load("prompts/paper-graph-experiment.md");
        this.paperGraphLimitationTemplate = load("prompts/paper-graph-limitation.md");
        this.paperGraphAssembleTemplate = load("prompts/paper-graph-assemble.md");
        this.paperGraphRelationsTemplate = load("prompts/paper-graph-relations.md");
        this.paperGraphValidateTemplate = load("prompts/paper-graph-validate.md");
        this.paperMainlineTemplate = load("prompts/paper-mainline.md");
        this.projectGraphResolveTemplate = load("prompts/project-graph-resolve.md");
        this.projectGraphRelationsTemplate = load("prompts/project-graph-relations.md");
        this.crossPaperMatchTemplate = load("prompts/cross-paper-match.md");
        this.crossPaperCompareTemplate = load("prompts/cross-paper-compare.md");
        this.crossPaperReportTemplate = load("prompts/cross-paper-report.md");
        this.candidateScreeningTemplate = load("prompts/paper-candidate-screening.md");
        this.paperBasicExtractionTemplate = load("prompts/paper-basic-extraction.md");
        this.paperRelationAnalysisTemplate = load("prompts/paper-relation-analysis.md");
    }

    public String summary() {
        return summaryTemplate;
    }

    public String compare() {
        return compareTemplate;
    }

    /** 知识库原子知识抽取（既有知识库能力保留） */
    public String knowledge() {
        return knowledgeTemplate;
    }

    public String qa() {
        return qaTemplate;
    }

    public String researchGap() {
        return researchGapTemplate;
    }

    /** 阅读器选中文本处理（解释 / 总结 / 翻译 / 追问），输出纯文本 */
    public String selection() {
        return selectionTemplate;
    }

    /** 阅读器全文提问（未选中文本时针对整篇论文回答），输出纯文本 */
    public String paperFulltextQa() {
        return paperFulltextQaTemplate;
    }

    /** 参考文献引用意图分析，输出 JSON */
    public String citationIntent() {
        return citationIntentTemplate;
    }

    /** 全文翻译（段落级），输出纯文本译文 */
    public String translate() {
        return translateTemplate;
    }

    /** 工具计划器，输出严格 JSON 计划 */
    public String planner() {
        return plannerTemplate;
    }

    /** 任务分类器，只输出任务类型与目标，不决定权限与工具 */
    public String taskClassifier() {
        return taskClassifierTemplate;
    }

    // ---- 单篇论文知识图谱新版 prompt 组（阶段 3） ----

    /** 全文理解：通读当前目标论文，建立整体研究逻辑 */
    public String paperGraphUnderstand() {
        return paperGraphUnderstandTemplate;
    }

    /** 研究背景板块提取 */
    public String paperGraphBackground() {
        return paperGraphBackgroundTemplate;
    }

    /** 研究方法板块提取（方法性质与内部结构） */
    public String paperGraphMethod() {
        return paperGraphMethodTemplate;
    }

    /** 实验结果板块提取（实验记录/发现/结论分层） */
    public String paperGraphExperiment() {
        return paperGraphExperimentTemplate;
    }

    /** 不足与局限提取（作者明确指出 vs AI 分析） */
    public String paperGraphLimitation() {
        return paperGraphLimitationTemplate;
    }

    /** 层级组装：中心论文 → 四个一级板块 → 具体知识 */
    public String paperGraphAssemble() {
        return paperGraphAssembleTemplate;
    }

    /** 重要语义关联识别：仅受控六类且有证据 */
    public String paperGraphRelations() {
        return paperGraphRelationsTemplate;
    }

    /** 证据/结构校验 */
    public String paperGraphValidate() {
        return paperGraphValidateTemplate;
    }

    /** 研究主线流程图：基于现有正式图谱优先、原文补充，组织五阶段流程节点与连接 */
    public String paperMainline() {
        return paperMainlineTemplate;
    }

    // ---- 项目级知识图谱 prompt ----

    /** 跨论文实体消歧判断 */
    public String projectGraphResolve() {
        return projectGraphResolveTemplate;
    }

    /** 跨论文语义关系抽取 */
    public String projectGraphRelations() {
        return projectGraphRelationsTemplate;
    }

    // ---- 跨论文知识关联与联合阅读 prompt ----

    /** 跨论文实体/知识体系判定（只输出 JSON 决策，不修改原始图谱） */
    public String crossPaperMatch() {
        return crossPaperMatchTemplate;
    }

    /** 联合阅读多论文原文对照分析（仅基于已定位原文证据） */
    public String crossPaperCompare() {
        return crossPaperCompareTemplate;
    }

    /** 多文献比较报告：仅基于所选论文正式知识图谱与跨论文关联生成 */
    public String crossPaperReport() {
        return crossPaperReportTemplate;
    }

    /** 论文关联候选 AI 精筛（分开输出研究内容相关性与研究方法相关性） */
    public String candidateScreening() {
        return candidateScreeningTemplate;
    }

    /** 关联论文基础研究信息提取（9 项固定字段，带原文证据、页码与状态） */
    public String paperBasicExtraction() {
        return paperBasicExtractionTemplate;
    }

    /** 核心论文与关联论文重要研究关系分析（6 类正向关系，双方证据与页码） */
    public String paperRelationAnalysis() {
        return paperRelationAnalysisTemplate;
    }

    private String load(String path) {
        try {
            ClassPathResource resource = new ClassPathResource(path);
            return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("提示词模板缺失：" + path, ex);
        }
    }
}
