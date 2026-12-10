package com.researchos.model;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 离线模型实现：按提示词类型返回符合约定的 JSON，保证无 Key、无网络也能跑通摘要与比较。
 * 必须与真实实现返回同一结构，否则切到真实模型时前端会解析失败。
 * 由 ModelClientConfig 决定是否启用，不用注解条件。
 */
public class MockModelClient implements ModelClient {

    private static final Pattern ID_PATTERN = Pattern.compile("ID=(\\d+)");

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        if (systemPrompt != null && systemPrompt.contains("模型调用演示")) {
            return "离线模拟回答：我是 mock 模型，用于验证密钥、BaseURL 与调用链路；"
                    + "在档案中填入真实服务地址与 API Key 后，这里会返回真实模型的回答。";
        }
        if (systemPrompt != null && systemPrompt.contains("paperTranslate")) {
            return translateText();
        }
        if (systemPrompt != null && systemPrompt.contains("paperSelection")) {
            return selectionText(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("knowledgeRelations")) {
            return relationsJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("researchGaps")) {
            return researchGapsJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("learningPath")) {
            return learningPathJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("citationIntent")) {
            return citationIntentJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("citations")) {
            return qaJson();
        }
        if (systemPrompt != null && systemPrompt.contains("knowledgeType")) {
            return knowledgeJson();
        }
        if (systemPrompt != null && systemPrompt.contains("dimensions")) {
            return compareJson(userPrompt);
        }
        return summaryJson();
    }

    /**
     * 全文翻译：返回纯文本占位译文，保持与真实实现相同的输出形态，
     * 便于离线模式下验证分段、断点续译与缓存链路。
     */
    private String translateText() {
        return "离线模拟译文：本段为占位翻译，接入真实模型后会输出符合学术表达的目标语言译文。";
    }

    /**
     * 选中文本处理：返回纯文本（非 JSON），与真实实现的输出形态保持一致。
     * 按 userPrompt 中的处理方式给出不同文案，便于前端四种动作都能验证。
     */
    private String selectionText(String userPrompt) {
        String action = "EXPLAIN";
        if (userPrompt != null) {
            Matcher matcher = Pattern.compile("处理方式：([A-Z]+)").matcher(userPrompt);
            if (matcher.find()) {
                action = matcher.group(1);
            }
        }
        return switch (action) {
            case "SUMMARIZE" -> """
                    离线模式：选中文本要点如下。
                    1) 作者提出了一个明确的研究问题，并给出了对应的方法路径。
                    2) 结果部分给出了可复核的实验结论，并讨论了适用边界。
                    接入真实模型后会基于原文给出更精确的要点提炼。""";
            case "TRANSLATE" -> """
                    Offline mode: this is a plain-text placeholder translation of the selected passage. \
                    After connecting a real model, the translation will follow academic English style.""";
            case "ASK" -> """
                    离线模式：基于选中文本作答——该段落描述的是论文的核心方法环节，说明了输入、处理过程与输出结果之间的关系。
                    接入真实模型后会结合选中原文给出可追溯的回答。""";
            default -> """
                    离线模式：逐句解释如下。
                    1) 第一句交代了研究背景与问题定位。
                    2) 第二句说明了所采用的方法及其适用条件。
                    接入真实模型后会给出更细致的术语解释与上下文定位。""";
        };
    }

    /**
     * 关系推荐：从输入清单里取前两个不同 ID，保证离线模式也能产生可审核的候选关系。
     */
    private String relationsJson(String userPrompt) {
        List<Long> ids = new ArrayList<>();
        if (userPrompt != null) {
            Matcher matcher = ID_PATTERN.matcher(userPrompt);
            while (matcher.find() && ids.size() < 2) {
                long id = Long.parseLong(matcher.group(1));
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        if (ids.size() < 2) {
            return "{\"relations\":[]}";
        }
        return """
                {
                  "relations": [
                    {
                      "sourceId": %d,
                      "targetId": %d,
                      "relationType": "EXTENDS",
                      "label": "离线模式：方法扩展",
                      "description": "离线模式候选关系，接入真实模型后会基于知识内容给出关系判断与依据。",
                      "evidenceType": "INFERRED",
                      "sourcePaperId": null,
                      "confidence": 0.72,
                      "evidenceText": "离线模式证据片段"
                    }
                  ]
                }
                """.formatted(ids.get(0), ids.get(1));
    }

    /**
     * 科研空白：返回两条可审核的候选空白，evidence 为空数组，避免伪造文献证据。
     */
    private String researchGapsJson(String userPrompt) {
        long paperId = 0L;
        if (userPrompt != null) {
            Matcher matcher = Pattern.compile("paperId=(\\d+)").matcher(userPrompt);
            if (matcher.find()) {
                paperId = Long.parseLong(matcher.group(1));
            }
        }
        return """
                {
                  "gaps": [
                    {
                      "title": "离线模式：跨数据集泛化能力验证空白",
                      "description": "现有知识多集中在单一数据集上的结果，缺少跨数据集、跨领域的泛化验证。",
                      "gapType": "RESEARCH_GAP",
                      "rationale": "涉及研究：paperId=%d 及对应知识条目；判断依据：已审核知识覆盖了方法与应用，但没有覆盖跨数据集验证；证据属性：[模型归纳] 离线模式占位判断。",
                      "feasibility": "可在现有方法基础上补充 2-3 个公开数据集实验。",
                      "potentialValue": "提升结论的可迁移性与可信度。",
                      "confidence": 0.68,
                      "evidence": [{"paperId": %d, "pageNumber": null, "evidenceText": "离线模式证据片段"}]
                    },
                    {
                      "title": "离线模式：长期效果与失效边界研究不足",
                      "description": "现有结果以短期指标为主，缺少对长期运行、边界条件与失效模式的分析。",
                      "gapType": "DIRECTION",
                      "rationale": "涉及研究：paperId=%d 及对应知识条目；判断依据：知识条目中包含结果与局限，但未形成系统性失效分析；证据属性：[模型归纳] 离线模式占位判断。",
                      "feasibility": "需要补充纵向实验与错误分析。",
                      "potentialValue": "为后续改进提供明确的问题清单。",
                      "confidence": 0.61,
                      "evidence": []
                    }
                  ]
                }
                """.formatted(paperId, paperId, paperId);
    }


    /**
     * 问答：故意带一条编造的引用（chunkId=999999），用于验证引用五条校验会将其丢弃；
     * 有效引用由 CitationService 回退到本次真实召回的分块证据。
     */
    private String qaJson() {
        return """
                {
                  "answer": "离线模式：已基于项目证据生成回答。当前证据显示，该项目的研究围绕 Abstract 所描述的问题展开，涉及研究方法、数据与材料、实验结果与结论等多个方面。综合来看，文献提出了明确的研究问题，并给出了相应的方法路径；在结果与结论部分，作者总结了主要发现及其适用边界。接入真实模型后，会在此基础上进一步给出更充分的对比分析、结论冲突识别与后续研究建议。",
                  "citations": [
                    {"chunkId": 999999, "quote": "编造证据片段"}
                  ]
                }
                """;
    }

    /**
     * 学习路径：从用户提示中抽取知识节点，按出现顺序生成 3-4 个步骤，
     * 保证离线模式也能验证"生成-归档-展示"全链路。
     */
    private String learningPathJson(String userPrompt) {
        List<Long> ids = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        Matcher matcher = Pattern.compile("knowledgeId=(\\d+) \\| 标题=([^|\\n]+)")
                .matcher(userPrompt == null ? "" : userPrompt);
        while (matcher.find() && ids.size() < 4) {
            ids.add(Long.parseLong(matcher.group(1)));
            titles.add(matcher.group(2).trim());
        }
        if (ids.isEmpty()) {
            return "{\"goal\":\"离线模式：暂无可用知识节点\",\"steps\":[],\"suggestion\":\"请先审核知识后再生成\"}";
        }
        StringBuilder steps = new StringBuilder();
        for (int index = 0; index < ids.size(); index++) {
            if (index > 0) {
                steps.append(',');
            }
            steps.append("""
                    {"knowledgeId":%d,"title":"%s","reason":"离线模式：按知识依赖顺序建议先掌握该节点","action":"阅读并梳理核心概念"}
                    """.formatted(ids.get(index), jsonEscape(titles.get(index))));
        }
        return """
                {
                  "goal": "离线模式：围绕项目知识图谱的基础学习路径",
                  "steps": [%s],
                  "suggestion": "离线模式建议：完成上述节点后，沿知识图谱关系继续扩展到相邻知识区域；接入真实模型后会给出更具体的学习安排。"
                }
                """.formatted(steps);
    }

    private String jsonEscape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * 引用意图：从用户提示里抽取 referenceId，按顺序给出背景/方法/对比三类意图，
     * 保证离线模式也能验证"分析-回写-展示"链路。
     */
    private String citationIntentJson(String userPrompt) {
        List<Long> ids = new ArrayList<>();
        Matcher matcher = Pattern.compile("referenceId=(\\d+)").matcher(userPrompt == null ? "" : userPrompt);
        while (matcher.find() && ids.size() < 3) {
            long id = Long.parseLong(matcher.group(1));
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            return "{\"citations\":[]}";
        }
        String[] intents = {"BACKGROUND", "METHOD", "COMPARISON"};
        String[] relations = {"IMPROVES", "EXTENDS", "CONTRASTS"};
        StringBuilder citations = new StringBuilder();
        for (int index = 0; index < ids.size(); index++) {
            if (index > 0) {
                citations.append(',');
            }
            citations.append("""
                    {"referenceId":%d,"intent":"%s","relation":"%s","analysisText":"离线模式：根据参考文献主题与本文研究问题推断其引用目的，属于 AI 归纳。","evidenceType":"INFERRED","evidencePage":1,"evidenceText":"离线模式证据片段","confidence":0.66}
                    """.formatted(ids.get(index), intents[index % intents.length],
                    relations[index % relations.length]));
        }
        return "{\"citations\":[" + citations + "]}";
    }

    private String summaryJson() {
        return """
                {
                  "researchProblem": "离线模式：研究问题待接入真实模型后生成",
                  "method": "离线模式：研究方法",
                  "dataAndMaterials": "离线模式：数据与材料",
                  "experiments": "离线模式：实验设计",
                  "results": "离线模式：主要结果",
                  "innovations": ["离线模式：创新点一"],
                  "limitations": ["离线模式：局限一"],
                  "conclusions": "离线模式：结论",
                  "keywords": ["离线模式", "知识管理"],
                  "sources": [
                    {"field": "method", "pageNumber": 1, "evidenceText": "离线模式证据片段"},
                    {"field": "results", "pageNumber": 1, "evidenceText": "离线模式证据片段"},
                    {"field": "conclusions", "pageNumber": 1, "evidenceText": "离线模式证据片段"}
                  ]
                }
                """;
    }

    private String compareJson(String userPrompt) {
        List<Long> paperIds = new ArrayList<>();
        Matcher matcher = Pattern.compile("=== 文献 (\\d+) ===")
                .matcher(userPrompt == null ? "" : userPrompt);
        while (matcher.find() && paperIds.size() < 4) {
            long id = Long.parseLong(matcher.group(1));
            if (!paperIds.contains(id)) {
                paperIds.add(id);
            }
        }
        String[] dimensions = {"研究背景", "研究问题", "理论基础", "研究方法", "方法组成与实施流程",
                "数据来源", "数据预处理", "数据标注与增强", "数据集划分", "实验设计",
                "评价指标", "研究结果", "创新点", "局限性"};
        StringBuilder dimensionJson = new StringBuilder();
        for (int index = 0; index < dimensions.length; index++) {
            if (index > 0) {
                dimensionJson.append(',');
            }
            dimensionJson.append("{\"dimension\":\"").append(dimensions[index]).append("\",\"items\":[");
            for (int paperIndex = 0; paperIndex < paperIds.size(); paperIndex++) {
                if (paperIndex > 0) {
                    dimensionJson.append(',');
                }
                dimensionJson.append("{\"paperId\":").append(paperIds.get(paperIndex))
                        .append(",\"value\":\"无法确认\"}");
            }
            dimensionJson.append("]}");
        }
        return """
                {
                  "dimensions": [%s],
                  "summary": "离线模式：仅能确认各文献在所选维度上缺少可核对信息，未发现明确的学术继承或改进关系。",
                  "sources": []
                }
                """.formatted(dimensionJson);
    }

    private String knowledgeJson() {
        return """
                {
                  "items": [
                    {
                      "title": "离线模式：候选知识一",
                      "content": "这是离线模式生成的候选知识，接入真实模型后会基于原文抽取。",
                      "knowledgeType": "FINDING",
                      "entities": [],
                      "keywords": ["离线模式", "候选知识"],
                      "evidenceType": "INFERRED",
                      "confidence": 0.8,
                      "sources": [{"pageNumber": 1, "section": null, "evidenceText": "离线模式证据片段"}]
                    },
                    {
                      "title": "离线模式：候选知识二",
                      "content": "这是离线模式生成的第二条候选知识，审核通过前不会进入检索范围。",
                      "knowledgeType": "METHOD",
                      "entities": [],
                      "keywords": ["离线模式", "知识审核"],
                      "evidenceType": "INFERRED",
                      "confidence": 0.7,
                      "sources": [{"pageNumber": 1, "section": null, "evidenceText": "离线模式证据片段"}]
                    }
                  ]
                }
                """;
    }
}
