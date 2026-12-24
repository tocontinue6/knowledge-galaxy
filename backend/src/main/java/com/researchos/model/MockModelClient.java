package com.researchos.model;

import com.researchos.common.util.JsonUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        if (systemPrompt != null && systemPrompt.contains("研究主线流程图")) {
            return paperMainlineJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("paperGraphUnderstand")) {
            return paperGraphUnderstandJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("paperGraphBackground")) {
            return paperGraphBackgroundJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("paperGraphMethod")) {
            return paperGraphMethodJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("paperGraphExperiment")) {
            return paperGraphExperimentJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("paperGraphLimitation")) {
            return paperGraphLimitationJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("paperGraphAssemble")) {
            return paperGraphAssembleJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("paperGraphRelations")) {
            return paperGraphRelationsJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("projectGraphResolve")) {
            return "{\"decisions\": []}";
        }
        if (systemPrompt != null && systemPrompt.contains("projectGraphRelations")) {
            return "{\"relations\": []}";
        }
        if (systemPrompt != null && systemPrompt.contains("paperGraphValidate")) {
            return paperGraphValidateJson();
        }
        if (systemPrompt != null && systemPrompt.contains("crossPaperMatch")) {
            return "{\"decisions\": [], \"canonical_name\": \"\", \"aliases\": []}";
        }
        if (systemPrompt != null && systemPrompt.contains("crossPaperCompare")) {
            return "{\"papers\": [], \"commonalities\": [], \"differences\": [], "
                    + "\"note\": \"离线演示模式未生成对照分析，请接入真实模型后重试。\"}";
        }
        if (systemPrompt != null && systemPrompt.contains("crossPaperReport")) {
            return "{\"commonMethods\": [], \"dataProcessing\": [], \"experimentTechniques\": [], "
                    + "\"paperProsCons\": [], \"sources\": [], "
                    + "\"overallSummary\": \"离线演示模式未生成模型对比分析，以下为基于论文知识图谱与跨论文关联的结构化对比。\"}";
        }
        if (systemPrompt != null && systemPrompt.contains("researchGaps")) {
            return researchGapsJson(userPrompt);
        }
        if (systemPrompt != null && systemPrompt.contains("paper-candidate-screening")) {
            return candidateScreeningJson(userPrompt);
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
    /** 离线演示：候选知识关联精筛。只返回保守的 NONE + 待验证结果，不伪造关联。 */
    private String candidateScreeningJson(String userPrompt) {
        List<Map<String, Object>> candidates = new ArrayList<>();
        if (userPrompt != null) {
            Matcher matcher = Pattern.compile("candidateId=(\\d+)").matcher(userPrompt);
            while (matcher.find()) {
                long candidateId = Long.parseLong(matcher.group(1));
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("candidateId", candidateId);
                item.put("connectionType", "NONE");
                item.put("matchedKnowledgeNodeId", null);
                item.put("matchedKnowledgeNodeTitle", null);
                item.put("sameEntityStrength", 0);
                item.put("familyMemberStrength", 0);
                item.put("variantStrength", 0);
                item.put("problemSimilarity", 0);
                item.put("routeComparisonValue", 0);
                item.put("candidateMethod", "离线演示模式未解析候选方法");
                item.put("coreMethod", "离线演示模式未解析核心方法");
                item.put("technicalComparison", "离线演示模式未进行技术异同比较，请接入真实模型后重试。");
                item.put("associationReason", "离线演示模式未发现与核心论文正式知识节点的可靠关联，需接入真实模型进一步判断。");
                item.put("coreEvidence", "离线演示模式未读取核心知识节点原文证据");
                item.put("candidateEvidence", "离线演示模式未读取候选论文原文证据");
                item.put("confidence", "LOW");
                item.put("verificationStatus", "PENDING_VERIFY");
                item.put("yearValue", "NORMAL");
                candidates.add(item);
            }
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("candidates", candidates);
        return JsonUtils.toJson(root);
    }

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

    // ------------------------------------------------------------------ 单篇论文研究主线流程图（离线演示）

    /**
     * 离线演示：从提示中的正式图谱内容映射为五阶段研究主线节点、流程连接与 VERIFY 关联，
     * 节点引用真实 formalNodeId 与 formalEvidenceId，保持与真实模型相同的输出结构，便于验证链路。
     */
    private String paperMainlineJson(String userPrompt) {
        Map<String, Object> payload = extractPayload(userPrompt);
        List<Map<String, Object>> formalNodes = new ArrayList<>();
        if (payload != null && payload.get("formalGraph") instanceof Map<?, ?> graph
                && graph.get("nodes") instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?> raw) {
                    Map<String, Object> mapped = new LinkedHashMap<>();
                    raw.forEach((key, value) -> mapped.put(String.valueOf(key), value));
                    formalNodes.add(mapped);
                }
            }
        }
        Map<String, List<Map<String, Object>>> nodesByStage = new LinkedHashMap<>();
        int index = 1;
        for (Map<String, Object> formalNode : formalNodes) {
            String stage = mainlineStageFor(
                    formalNode.get("board") == null ? null : String.valueOf(formalNode.get("board")),
                    formalNode.get("knowledgeType") == null ? null : String.valueOf(formalNode.get("knowledgeType")));
            if (stage == null) {
                continue;
            }
            List<Map<String, Object>> stageNodes = nodesByStage.computeIfAbsent(stage, key -> new ArrayList<>());
            if (stageNodes.size() >= 3) {
                continue;
            }
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("key", "n" + index++);
            node.put("stage", stage);
            node.put("title", "离线演示：" + formalNode.get("title"));
            node.put("summary", formalNode.get("summary") == null ? "离线模式生成的研究主线节点"
                    : String.valueOf(formalNode.get("summary")));
            node.put("content", formalNode.get("content") == null ? "" : String.valueOf(formalNode.get("content")));
            if ("METHOD".equals(stage)) {
                node.put("methodMark", mainlineMarkFor(
                        formalNode.get("methodNature") == null ? null : String.valueOf(formalNode.get("methodNature"))));
                node.put("methodMarkReason", "离线演示依据现有正式图谱方法性质");
            } else {
                node.put("methodMark", null);
                node.put("methodMarkReason", "");
            }
            node.put("originFormalNodeId", formalNode.get("formalNodeId"));
            node.put("needsConfirmation", false);
            List<Map<String, Object>> refs = new ArrayList<>();
            if (formalNode.get("evidence") instanceof List<?> evidenceList) {
                for (Object evidence : evidenceList) {
                    if (evidence instanceof Map<?, ?> evidenceMap && evidenceMap.get("formalEvidenceId") != null) {
                        refs.add(Map.of("formalEvidenceId", evidenceMap.get("formalEvidenceId")));
                    }
                }
            }
            node.put("evidenceRefs", refs);
            stageNodes.add(node);
        }
        List<Map<String, Object>> nodes = new ArrayList<>();
        nodesByStage.values().forEach(nodes::addAll);
        List<Map<String, Object>> edges = new ArrayList<>();
        List<String> stageOrder = List.of("PROBLEM", "METHOD", "EXPERIMENT_DESIGN", "RESULT", "CONCLUSION");
        for (int i = 0; i < stageOrder.size() - 1; i++) {
            List<Map<String, Object>> fromStage = nodesByStage.get(stageOrder.get(i));
            List<Map<String, Object>> toStage = nodesByStage.get(stageOrder.get(i + 1));
            if (fromStage == null || toStage == null || fromStage.isEmpty() || toStage.isEmpty()) {
                continue;
            }
            Map<String, Object> edge = new LinkedHashMap<>();
            edge.put("sourceKey", fromStage.get(0).get("key"));
            edge.put("targetKey", toStage.get(0).get("key"));
            edge.put("edgeType", "FLOW");
            edge.put("label", "流程顺序");
            edge.put("description", "离线演示：按研究阶段顺序连接");
            edge.put("originFormalRelationId", null);
            edge.put("needsConfirmation", false);
            edge.put("evidenceRefs", new ArrayList<>());
            edges.add(edge);
        }
        List<Map<String, Object>> resultNodes = nodesByStage.get("RESULT");
        List<Map<String, Object>> methodNodes = nodesByStage.get("METHOD");
        if (resultNodes != null && !resultNodes.isEmpty() && methodNodes != null && !methodNodes.isEmpty()) {
            Map<String, Object> verifyEdge = new LinkedHashMap<>();
            verifyEdge.put("sourceKey", resultNodes.get(0).get("key"));
            verifyEdge.put("targetKey", methodNodes.get(0).get("key"));
            verifyEdge.put("edgeType", "VERIFY");
            verifyEdge.put("label", "验证关联");
            verifyEdge.put("description", "离线演示：实验结果关联到对应方法或模块");
            verifyEdge.put("originFormalRelationId", null);
            verifyEdge.put("needsConfirmation", false);
            List<Map<String, Object>> refs = new ArrayList<>();
            Object evidence = ((List<?>) resultNodes.get(0).get("evidenceRefs")).isEmpty()
                    ? methodNodes.get(0).get("evidenceRefs") : resultNodes.get(0).get("evidenceRefs");
            if (evidence instanceof List<?> list) {
                for (Object item : list) {
                    refs.add(Map.of("formalEvidenceId", ((Map<?, ?>) item).get("formalEvidenceId")));
                }
            }
            verifyEdge.put("evidenceRefs", refs);
            edges.add(verifyEdge);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nodes", nodes);
        result.put("edges", edges);
        return JsonUtils.toJson(result);
    }

    private String mainlineStageFor(String board, String knowledgeType) {
        String type = knowledgeType == null ? "" : knowledgeType.trim().toUpperCase();
        String boardKey = board == null ? "" : board.trim().toUpperCase();
        if ("BACKGROUND".equals(boardKey) || "PROBLEM".equals(type) || "MOTIVATION".equals(type)) {
            return "PROBLEM";
        }
        if ("METHOD".equals(boardKey) && !"BOARD".equals(type)) {
            return "METHOD";
        }
        if ("EXPERIMENT".equals(type) || "DATASET".equals(type) || "METRIC".equals(type)) {
            return "EXPERIMENT_DESIGN";
        }
        if ("FINDING".equals(type)) {
            return "RESULT";
        }
        if ("CONCLUSION".equals(type)) {
            return "CONCLUSION";
        }
        return null;
    }

    private String mainlineMarkFor(String methodNature) {
        String nature = methodNature == null ? "" : methodNature.trim().toUpperCase();
        return switch (nature) {
            case "ORIGINAL" -> "INNOVATIVE";
            case "IMPROVED" -> "IMPROVED";
            default -> "EXISTING";
        };
    }

    // ------------------------------------------------------------------ 单篇论文知识图谱新版 prompt 组（阶段 3）

    private String paperGraphUnderstandJson(String userPrompt) {
        return """
                {
                  "researchField": "离线模拟研究领域",
                  "researchProblem": "离线模式：论文研究问题待接入真实模型后生成",
                  "overallLogic": "离线模式：论文围绕研究问题展开，采用相应方法并通过实验验证，最后总结局限与未来方向。",
                  "backgroundSummary": "离线模式：研究背景概括",
                  "methodSummary": "离线模式：研究方法概括",
                  "experimentSummary": "离线模式：实验设计概括",
                  "limitationSummary": "离线模式：局限概括",
                  "coreEntities": [],
                  "sectionMap": [],
                  "coverage": {
                    "hasBackground": true,
                    "hasMethod": true,
                    "hasExperiment": true,
                    "hasLimitation": true
                  }
                }
                """;
    }

    private String paperGraphBackgroundJson(String userPrompt) {
        String snippet = extractPaperSnippet(userPrompt);
        return """
                {
                  "nodes": [
                    {
                      "key": "bg_1",
                      "knowledgeType": "PROBLEM",
                      "title": "离线模式：研究问题与挑战",
                      "summary": "离线模式生成的背景节点，接入真实模型后会基于论文原文提取。",
                      "content": "离线模式占位内容：接入真实模型后将依据论文引言与问题陈述提取研究背景、问题挑战与研究动机。",
                      "parentKey": null,
                      "claimNature": "AUTHOR_EXPLICIT",
                      "attributes": {"category": "问题挑战"},
                      "confidence": 0.75,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null
                        }
                      ]
                    }
                  ]
                }
                """.formatted(jsonEscape(snippet));
    }

    private String paperGraphMethodJson(String userPrompt) {
        String snippet = extractPaperSnippet(userPrompt);
        return """
                {
                  "nodes": [
                    {
                      "key": "m_1",
                      "knowledgeType": "MODEL",
                      "title": "离线模式：整体研究方法",
                      "summary": "离线模式生成的方法节点。",
                      "content": "离线模式占位内容：接入真实模型后将依据论文方法章节提取方法、模型、算法与改进点。",
                      "parentKey": null,
                      "claimNature": "AUTHOR_EXPLICIT",
                      "methodNature": "ORIGINAL",
                      "attributes": {
                        "inputs": "论文输入",
                        "outputs": "论文输出",
                        "composition": [{"moduleKey": "m_2", "role": "核心模块"}],
                        "workflow": [{"order": 1, "step": "核心处理", "moduleKey": "m_2", "description": "核心模块处理流程"}]
                      },
                      "confidence": 0.8,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null
                        }
                      ]
                    },
                    {
                      "key": "m_2",
                      "knowledgeType": "MODEL_MODULE",
                      "title": "离线模式：核心模块",
                      "summary": "离线模式生成的模型内部模块。",
                      "content": "离线模式占位内容：描述核心模块的作用、输入输出与在流程中的位置。",
                      "parentKey": "m_1",
                      "claimNature": "AUTHOR_EXPLICIT",
                      "methodNature": "ADOPTED",
                      "attributes": {
                        "role": "核心模块作用",
                        "inputs": "模块输入",
                        "outputs": "模块输出"
                      },
                      "confidence": 0.75,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null
                        }
                      ]
                    }
                  ]
                }
                """.formatted(jsonEscape(snippet), jsonEscape(snippet));
    }

    private String paperGraphExperimentJson(String userPrompt) {
        String snippet = extractPaperSnippet(userPrompt);
        List<String> methodKeys = new ArrayList<>();
        Matcher matcher = Pattern.compile("key=(m_[a-zA-Z0-9_]+)").matcher(userPrompt == null ? "" : userPrompt);
        while (matcher.find() && methodKeys.size() < 3) {
            if (!methodKeys.contains(matcher.group(1))) {
                methodKeys.add(matcher.group(1));
            }
        }
        String methodKeyJson = methodKeys.isEmpty()
                ? "[]"
                : "[\"" + String.join("\",\"", methodKeys) + "\"]";
        return """
                {
                  "nodes": [
                    {
                      "key": "e_ds_1",
                      "knowledgeType": "DATASET",
                      "title": "离线模式：实验数据集",
                      "summary": "离线模式生成的共享数据集节点。",
                      "content": "离线模式占位内容：接入真实模型后将依据论文实验章节提取数据集来源、规模与划分。",
                      "parentKey": null,
                      "claimNature": "AUTHOR_EXPLICIT",
                      "attributes": {},
                      "confidence": 0.72,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null
                        }
                      ]
                    },
                    {
                      "key": "e_metric_1",
                      "knowledgeType": "METRIC",
                      "title": "离线模式：评价指标",
                      "summary": "离线模式生成的评价指标节点。",
                      "content": "离线模式占位内容：接入真实模型后将依据论文实验章节提取评价指标及其定义。",
                      "parentKey": null,
                      "claimNature": "AUTHOR_EXPLICIT",
                      "attributes": {},
                      "confidence": 0.72,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null
                        }
                      ]
                    },
                    {
                      "key": "e_1",
                      "knowledgeType": "EXPERIMENT",
                      "title": "离线模式：具体实验记录",
                      "summary": "离线模式生成的实验记录节点。",
                      "content": "离线模式占位内容：接入真实模型后将按具体实验记录实验目的、设置、数据集、指标、方法、结果数值。",
                      "parentKey": null,
                      "claimNature": "AUTHOR_EXPLICIT",
                      "attributes": {
                        "experimentType": "离线模式未明确",
                        "purpose": "离线模式占位实验目的",
                        "setup": "离线模式占位实验设置",
                        "datasetKeys": ["e_ds_1"],
                        "metricKeys": ["e_metric_1"],
                        "methodKeys": %s,
                        "results": [
                          {
                            "datasetKey": "e_ds_1",
                            "metricKey": "e_metric_1",
                            "method": "离线模式方法",
                            "value": null,
                            "baseline": null,
                            "comparison": "离线模式未提供真实数值，接入真实模型后按原文填写",
                            "evidencePage": null
                          }
                        ],
                        "findings": "离线模式实验发现占位"
                      },
                      "confidence": 0.78,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null
                        }
                      ]
                    },
                    {
                      "key": "e_finding_1",
                      "knowledgeType": "FINDING",
                      "title": "离线模式：实验发现",
                      "summary": "对实验结果的解释占位。",
                      "content": "离线模式占位内容：区分实验记录与对结果的解释，接入真实模型后按原文生成。",
                      "parentKey": "e_1",
                      "claimNature": "AUTHOR_EXPLICIT",
                      "attributes": {},
                      "confidence": 0.72,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null
                        }
                      ]
                    },
                    {
                      "key": "e_conclusion_1",
                      "knowledgeType": "CONCLUSION",
                      "title": "离线模式：研究结论",
                      "summary": "作者研究结论占位。",
                      "content": "离线模式占位内容：区分实验发现与研究结论，接入真实模型后按原文生成。",
                      "parentKey": null,
                      "claimNature": "AUTHOR_EXPLICIT",
                      "attributes": {},
                      "confidence": 0.72,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null
                        }
                      ]
                    }
                  ]
                }
                """.formatted(jsonEscape(snippet), jsonEscape(snippet), methodKeyJson,
                jsonEscape(snippet), jsonEscape(snippet), jsonEscape(snippet));
    }

    private String paperGraphLimitationJson(String userPrompt) {
        String snippet = extractPaperSnippet(userPrompt);
        return """
                {
                  "nodes": [
                    {
                      "key": "lim_1",
                      "knowledgeType": "LIMITATION",
                      "title": "离线模式：作者明确指出的局限",
                      "summary": "离线模式占位作者局限。",
                      "content": "离线模式占位内容：接入真实模型后将仅在作者明确讨论局限时输出，并绑定原文直接证据。",
                      "parentKey": null,
                      "claimNature": "AUTHOR_EXPLICIT",
                      "attributes": {"category": "适用范围", "analysisBasis": null},
                      "confidence": 0.7,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "DIRECT",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": null,
                          "evidenceLevel": null
                        }
                      ]
                    },
                    {
                      "key": "lim_2",
                      "knowledgeType": "LIMITATION",
                      "title": "AI 分析：离线模式泛化验证提示",
                      "summary": "离线模式占位 AI 分析。",
                      "content": "离线模式分析占位：论文实验覆盖范围有限，泛化能力需进一步验证；接入真实模型后会给出具体依据。",
                      "parentKey": null,
                      "claimNature": "AI_ANALYSIS",
                      "attributes": {"category": "泛化能力风险", "analysisBasis": "离线模式占位分析依据"},
                      "confidence": 0.62,
                      "needsConfirmation": false,
                      "evidence": [
                        {
                          "evidenceNature": "INFERRED",
                          "sourceKind": "PARAGRAPH",
                          "pageNumber": null,
                          "section": null,
                          "evidenceText": "%s",
                          "reasoning": "基于论文实验覆盖范围的占位推理，接入真实模型后给出真实依据",
                          "evidenceLevel": "TO_VERIFY"
                        }
                      ]
                    }
                  ]
                }
                """.formatted(jsonEscape(snippet), jsonEscape(snippet));
    }

    private String paperGraphAssembleJson(String userPrompt) {
        Map<String, Object> payload = extractPayload(userPrompt);
        List<Map<String, Object>> nodes = new ArrayList<>();
        if (payload != null && payload.get("nodes") instanceof List<?> list) {
            for (Object element : list) {
                if (!(element instanceof Map<?, ?> raw)) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("key", raw.get("key"));
                item.put("board", raw.get("board"));
                item.put("parentKey", raw.get("parentKey"));
                nodes.add(item);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nodes", nodes);
        result.put("merges", new ArrayList<>());
        return JsonUtils.toJson(result);
    }

    private String paperGraphRelationsJson(String userPrompt) {
        Map<String, Object> payload = extractPayload(userPrompt);
        if (payload == null || !(payload.get("nodes") instanceof List<?> list)) {
            return "{\"relations\":[]}";
        }
        Map<String, String> keyToType = new LinkedHashMap<>();
        Map<String, String> keyToSnippet = new LinkedHashMap<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> raw) {
                String key = raw.get("key") == null ? null : String.valueOf(raw.get("key"));
                String type = raw.get("knowledgeType") == null ? "" : String.valueOf(raw.get("knowledgeType"));
                if (key == null) {
                    continue;
                }
                keyToType.put(key, type);
                Object snippet = raw.get("evidenceSnippet");
                if (snippet != null) {
                    keyToSnippet.put(key, String.valueOf(snippet));
                }
            }
        }
        String experimentKey = null;
        String methodKey = null;
        String methodBoardKey = null;
        for (Map.Entry<String, String> entry : keyToType.entrySet()) {
            if ("EXPERIMENT".equals(entry.getValue()) && experimentKey == null) {
                experimentKey = entry.getKey();
            }
            if (("MODEL".equals(entry.getValue()) || "METHOD".equals(entry.getValue())
                    || "ALGORITHM".equals(entry.getValue())) && methodKey == null) {
                methodKey = entry.getKey();
            }
            if (methodBoardKey == null && keyToType.containsKey(entry.getKey())) {
                methodBoardKey = entry.getKey();
            }
        }
        if (experimentKey == null || methodKey == null || experimentKey.equals(methodKey)) {
            return "{\"relations\":[]}";
        }
        String snippet = keyToSnippet.getOrDefault(experimentKey, keyToSnippet.get(methodKey));
        if (snippet == null || snippet.isBlank()) {
            snippet = keyToSnippet.values().stream().filter(text -> text != null && !text.isBlank())
                    .findFirst().orElse(null);
        }
        if (snippet == null) {
            return "{\"relations\":[]}";
        }
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> relation = new LinkedHashMap<>();
        relation.put("sourceKey", experimentKey);
        relation.put("targetKey", methodKey);
        relation.put("relationType", "VERIFIES");
        relation.put("description", "离线模式占位关系：实验用于验证方法模型，接入真实模型后会基于原文给出具体依据。");
        relation.put("evidenceNature", "DIRECT");
        relation.put("confidence", 0.72);
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceNature", "DIRECT");
        evidence.put("sourceKind", "PARAGRAPH");
        evidence.put("pageNumber", null);
        evidence.put("section", null);
        evidence.put("evidenceText", snippet);
        evidence.put("reasoning", null);
        relation.put("evidence", List.of(evidence));
        result.put("relations", List.of(relation));
        return JsonUtils.toJson(result);
    }

    private String paperGraphValidateJson() {
        return """
                {
                  "valid": true,
                  "issues": [],
                  "summary": "离线模式：未发现需要拦截的结构或证据问题"
                }
                """;
    }

    private Map<String, Object> extractPayload(String userPrompt) {
        if (userPrompt == null) {
            return null;
        }
        int start = userPrompt.indexOf("已提取节点清单");
        int jsonStart = start >= 0 ? userPrompt.indexOf('{', start) : userPrompt.indexOf('{');
        if (jsonStart < 0) {
            jsonStart = userPrompt.indexOf('{');
        }
        int end = userPrompt.lastIndexOf('}');
        if (jsonStart < 0 || end <= jsonStart) {
            return null;
        }
        Map<?, ?> parsed = JsonUtils.fromJson(userPrompt.substring(jsonStart, end + 1), Map.class);
        if (parsed == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    /** 从用户提示的论文正文中取一段真实连续片段，保证离线模式证据能在原文块中命中 */
    private String extractPaperSnippet(String userPrompt) {
        if (userPrompt == null) {
            return "离线模式证据片段";
        }
        boolean afterBody = false;
        for (String rawLine : userPrompt.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (!afterBody) {
                if (line.startsWith("正文") || line.startsWith("以下为当前论文正文") || line.startsWith("论文片段")) {
                    afterBody = true;
                }
                continue;
            }
            if (line.startsWith("[第") || line.startsWith("【章节") || line.startsWith("以下为当前论文正文")
                    || line.startsWith("请") || line.startsWith("已提取") || line.startsWith("全文理解")) {
                continue;
            }
            if (line.length() >= 12) {
                return line.length() > 60 ? line.substring(0, 60) : line;
            }
        }
        return "离线模式证据片段";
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
