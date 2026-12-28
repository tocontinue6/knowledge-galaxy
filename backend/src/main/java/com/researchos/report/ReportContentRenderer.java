package com.researchos.report;

import com.researchos.common.util.JsonUtils;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 报告内容渲染：把结构化 JSON 展开为可读的 Markdown，并复用同一结果生成 DOCX/PDF。
 * 字段使用中文标签展示，未知字段保留原键名，保证模型输出变化时不会丢内容。
 */
public final class ReportContentRenderer {

    private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int MAX_SOURCE_DISPLAY = 50;
    private static final Map<String, String> TYPE_LABELS = Map.of(
            "PAPER_ANALYSIS", "单篇文献分析",
            "PAPER_COMPARE", "多文献比较");
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("researchProblem", "研究问题"),
            Map.entry("method", "研究方法"),
            Map.entry("dataAndMaterials", "数据与材料"),
            Map.entry("experiments", "实验设计"),
            Map.entry("results", "实验结果"),
            Map.entry("innovations", "创新点"),
            Map.entry("limitations", "局限性"),
            Map.entry("conclusions", "结论"),
            Map.entry("keywords", "关键词"),
            Map.entry("sources", "来源证据"),
            Map.entry("dimensions", "比较维度"),
            Map.entry("dimension", "维度"),
            Map.entry("items", "条目"),
            Map.entry("value", "取值"),
            Map.entry("paperId", "文献 ID"),
            Map.entry("pageNumber", "页码"),
            Map.entry("evidenceText", "证据原文"),
            Map.entry("summary", "综述"),
            Map.entry("rawText", "原始输出"),
            Map.entry("notice", "说明"),
            Map.entry("goal", "学习目标"),
            Map.entry("steps", "学习步骤"),
            Map.entry("knowledgeId", "知识节点 ID"),
            Map.entry("reason", "推荐理由"),
            Map.entry("action", "建议动作"),
            Map.entry("suggestion", "延伸建议"),
            Map.entry("title", "标题"),
            Map.entry("description", "描述"),
            Map.entry("confidence", "置信度"),
            Map.entry("paperTitle", "论文标题"),
            Map.entry("content", "详细内容"),
            Map.entry("graphInfo", "图谱信息"),
            Map.entry("graphScope", "图谱来源"),
            Map.entry("graphRevision", "图谱修订号"),
            Map.entry("graphUpdatedAt", "图谱更新时间"),
            Map.entry("nodeCount", "节点数"),
            Map.entry("relationCount", "关系数"),
            Map.entry("evidenceCount", "证据数"),
            Map.entry("annotationCount", "批注数"),
            Map.entry("graphNotice", "图谱说明"),
            Map.entry("researchBackground", "研究背景（研究问题）"),
            Map.entry("researchMethods", "研究方法"),
            Map.entry("experimentalDesign", "实验设计"),
            Map.entry("paperConclusions", "论文结论"),
            Map.entry("overview", "概述"),
            Map.entry("points", "要点"),
            Map.entry("text", "正文"),
            Map.entry("details", "补充信息"),
            Map.entry("extraAnnotations", "其他阅读批注"),
            Map.entry("experimentalResults", "实验结果"),
            Map.entry("limitationsAndFuture", "不足与局限"),
            Map.entry("boardTitle", "板块名称"),
            Map.entry("boardSummary", "板块概述"),
            Map.entry("knowledgeType", "知识类型"),
            Map.entry("claimNature", "陈述性质"),
            Map.entry("methodNature", "方法性质"),
            Map.entry("experimentData", "实验数据"),
            Map.entry("evidenceItems", "原文证据"),
            Map.entry("needsConfirmation", "待确认"),
            Map.entry("children", "子节点"),
            Map.entry("section", "章节"),
            Map.entry("evidenceNature", "证据性质"),
            Map.entry("reasoning", "推理依据"),
            Map.entry("evidenceLevel", "证据程度"),
            Map.entry("semanticRelations", "重要语义关联"),
            Map.entry("sourceNode", "起点"),
            Map.entry("targetNode", "终点"),
            Map.entry("relationType", "关系类型"),
            Map.entry("relationDescription", "关系说明"),
            Map.entry("annotations", "阅读批注"),
            Map.entry("quote", "原文摘录"),
            Map.entry("comment", "批注内容"),
            Map.entry("color", "批注颜色"),
            Map.entry("analysisBasis", "分析依据"),
            Map.entry("participatingPapers", "参与比较论文"),
            Map.entry("publicationYear", "发表年份"),
            Map.entry("commonMethods", "共同研究方法对比"),
            Map.entry("researchRelations", "跨论文研究关系与方法演进"),
            Map.entry("knowledgeName", "共同知识"),
            Map.entry("papers", "涉及论文"),
            Map.entry("nodeTitle", "图谱节点"),
            Map.entry("usage", "在本文中的作用"),
            Map.entry("differences", "差异"),
            Map.entry("improvements", "改进点"),
            Map.entry("comparison", "对比结论"),
            Map.entry("dataProcessingComparison", "数据处理对比"),
            Map.entry("experimentComparison", "实验技术对比"),
            Map.entry("aspect", "对比方面"),
            Map.entry("approach", "具体做法"),
            Map.entry("paperProsCons", "各论文优缺点与局限"),
            Map.entry("advantages", "优点"),
            Map.entry("disadvantages", "缺点"),
            Map.entry("authorLimitations", "作者明确指出的局限"),
            Map.entry("aiLimitations", "AI 分析的潜在局限"),
            Map.entry("overallSummary", "综合对比结论"));

    private ReportContentRenderer() {
    }

    public static String toMarkdown(AnalysisReport report) {
        StringBuilder markdown = new StringBuilder();
        markdown.append("# ").append(safe(report.getTitle())).append("\n\n");
        markdown.append("- 报告类型：").append(typeLabel(report.getReportType())).append('\n');
        if (report.getModelName() != null && !report.getModelName().isBlank()) {
            markdown.append("- 生成模型：").append(report.getModelName()).append('\n');
        }
        List<Long> sourceIds = parseSourceIds(report.getSourceIds());
        if (!sourceIds.isEmpty()) {
            markdown.append("- 关联来源：")
                    .append(String.join("、", sourceIds.stream().limit(MAX_SOURCE_DISPLAY)
                            .map(String::valueOf).toList()))
                    .append('\n');
        }
        markdown.append("- 当前版本：v").append(report.getVersion() == null ? 1 : report.getVersion())
                .append('\n');
        if (report.getUpdatedAt() != null) {
            markdown.append("- 更新时间：").append(DATE_TIME_FORMAT.format(report.getUpdatedAt())).append('\n');
        }
        markdown.append("\n## 分析内容\n\n");
        Object content = JsonUtils.fromJson(report.getContent(), Object.class);
        appendValue(markdown, content, 2);
        if (report.getRemark() != null && !report.getRemark().isBlank()) {
            markdown.append("\n## 批注\n\n").append(report.getRemark().trim()).append("\n");
        }
        return markdown.toString();
    }

    public static List<Long> parseSourceIds(String sourceIds) {
        Long[] ids = JsonUtils.fromJson(sourceIds, Long[].class);
        return ids == null ? List.of() : List.of(ids);
    }

    public static String typeLabel(String reportType) {
        return TYPE_LABELS.getOrDefault(reportType, reportType == null ? "分析报告" : reportType);
    }

    private static void appendValue(StringBuilder markdown, Object value, int depth) {
        if (value == null) {
            markdown.append("（无数据）\n\n");
            return;
        }
        if (value instanceof Map<?, ?> map) {
            if (map.isEmpty()) {
                markdown.append("（无数据）\n\n");
                return;
            }
            String prefix = "#".repeat(Math.min(Math.max(depth, 3), 6));
            map.forEach((key, child) -> {
                markdown.append(prefix).append(' ').append(label(String.valueOf(key))).append("\n\n");
                appendValue(markdown, child, depth + 1);
            });
            return;
        }
        if (value instanceof List<?> list) {
            if (list.isEmpty()) {
                markdown.append("（无数据）\n\n");
                return;
            }
            boolean scalarList = list.stream().noneMatch(item -> item instanceof Map || item instanceof List);
            if (scalarList) {
                list.forEach(item -> markdown.append("- ").append(scalar(item)).append('\n'));
                markdown.append('\n');
                return;
            }
            int index = 1;
            for (Object item : list) {
                markdown.append("**条目 ").append(index++).append("**\n\n");
                appendValue(markdown, item, depth + 1);
            }
            return;
        }
        markdown.append(scalar(value)).append("\n\n");
    }

    private static String label(String key) {
        return FIELD_LABELS.getOrDefault(key, key);
    }

    private static String scalar(Object value) {
        String text = String.valueOf(value);
        return text.isBlank() ? "（空）" : text;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
