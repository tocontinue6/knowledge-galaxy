package com.researchos.papergraph;

import com.researchos.common.util.JsonUtils;
import com.researchos.model.MockModelClient;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 阶段 3 新版 prompt 组与离线模型输出契约：8 组 prompt 均加载且 MockModelClient 输出可解析的受控 JSON。
 */
class PaperGraphPromptTemplatesTest {

    @Test
    void allEightPaperGraphPrompts_shouldLoadWithDistinctMarkers() {
        com.researchos.model.PromptTemplates templates = new com.researchos.model.PromptTemplates();
        assertThat(templates.paperGraphUnderstand()).contains("paperGraphUnderstand");
        assertThat(templates.paperGraphBackground()).contains("paperGraphBackground");
        assertThat(templates.paperGraphMethod()).contains("paperGraphMethod");
        assertThat(templates.paperGraphExperiment()).contains("paperGraphExperiment");
        assertThat(templates.paperGraphLimitation()).contains("paperGraphLimitation");
        assertThat(templates.paperGraphAssemble()).contains("paperGraphAssemble");
        assertThat(templates.paperGraphRelations()).contains("paperGraphRelations");
        assertThat(templates.paperGraphValidate()).contains("paperGraphValidate");
    }

    @Test
    void mockModel_shouldReturnValidContractForEachPaperGraphPrompt() {
        MockModelClient client = new MockModelClient();
        String bodyPrompt = "论文ID：1\n标题：测试论文\n以下为当前论文正文（含物理页与章节标记），请提取「研究背景」板块节点并输出 JSON：\n"
                + "[第1页]\n【章节：1 引言】\n本文研究图神经网络在分子性质预测中的应用，并提出了改进模型。";

        Map<String, Object> understand = parse(client.complete("paperGraphUnderstand", bodyPrompt));
        assertThat(understand).containsKey("overallLogic").containsKey("coverage");

        assertNodes(client.complete("paperGraphBackground", bodyPrompt), "PROBLEM");
        assertNodes(client.complete("paperGraphMethod", bodyPrompt), "MODEL", "MODEL_MODULE");
        assertNodes(client.complete("paperGraphExperiment", bodyPrompt), "EXPERIMENT", "FINDING", "CONCLUSION");
        Map<String, Object> limitation = parse(client.complete("paperGraphLimitation", bodyPrompt));
        assertThat(nodes(limitation)).extracting(node -> node.get("claimNature"))
                .contains("AUTHOR_EXPLICIT", "AI_ANALYSIS");
    }

    @Test
    void mockModel_shouldAssembleHierarchyAndProduceControlledRelationWithRealEvidence() {
        MockModelClient client = new MockModelClient();
        String userPrompt = "论文ID：1\n标题：测试论文\n已提取节点清单（只能使用以下 key，禁止新增节点）：\n"
                + "{\"paperTitle\":\"测试论文\",\"nodes\":["
                + "{\"key\":\"m_1\",\"board\":\"METHOD\",\"knowledgeType\":\"MODEL\",\"title\":\"模型\",\"parentKey\":null},"
                + "{\"key\":\"e_1\",\"board\":\"EXPERIMENT\",\"knowledgeType\":\"EXPERIMENT\",\"title\":\"实验\",\"parentKey\":null,\"evidenceSnippet\":\"实验结果表明模型有效\"}"
                + "]}\n请输出层级组装结果 JSON。";
        Map<String, Object> assembled = parse(client.complete("paperGraphAssemble", userPrompt));
        assertThat(assembled).containsKey("nodes").containsKey("merges");

        String relationPrompt = "论文ID：1\n标题：测试论文\n已组装节点清单（只能使用以下 key）：\n"
                + "{\"paperTitle\":\"测试论文\",\"nodes\":["
                + "{\"key\":\"m_1\",\"board\":\"METHOD\",\"knowledgeType\":\"MODEL\",\"title\":\"模型\",\"parentKey\":null},"
                + "{\"key\":\"e_1\",\"board\":\"EXPERIMENT\",\"knowledgeType\":\"EXPERIMENT\",\"title\":\"实验\",\"parentKey\":null,\"evidenceSnippet\":\"实验结果表明模型有效\"}"
                + "]}\n请只输出受控六类重要语义关联 JSON。";
        Map<String, Object> relations = parse(client.complete("paperGraphRelations", relationPrompt));
        List<Map<String, Object>> relationList = listOfMaps(relations.get("relations"));
        assertThat(relationList).hasSize(1);
        assertThat(relationList.get(0).get("relationType")).isEqualTo("VERIFIES");
        assertThat(relationList.get(0)).containsKeys("sourceKey", "targetKey", "description", "evidence");

        Map<String, Object> validation = parse(client.complete("paperGraphValidate", "{}"));
        assertThat(validation).containsKeys("valid", "issues");
    }

    @Test
    void legacyGraphPromptsAndOldDraftService_shouldBeRemovedFromMainFlow() {
        com.researchos.model.PromptTemplates templates = new com.researchos.model.PromptTemplates();
        assertThat(Arrays.stream(com.researchos.model.PromptTemplates.class.getDeclaredMethods())
                .map(Method::getName))
                .doesNotContain("relations", "dedup", "learningPath", "graphDraft", "crossPaper");

        ClassLoader classLoader = getClass().getClassLoader();
        assertThat(classLoader.getResource("prompts/knowledge-relations.md")).isNull();
        assertThat(classLoader.getResource("prompts/knowledge-dedup.md")).isNull();
        assertThat(classLoader.getResource("prompts/learning-path.md")).isNull();
        assertThatThrownBy(() -> Class.forName("com.researchos.graph.KnowledgeGraphDraftService"))
                .isInstanceOf(ClassNotFoundException.class);

        assertThat(templates.paperGraphRelations())
                .contains("paperGraphRelations")
                .doesNotContain("AI_SUGGESTIBLE");
        assertThat(templates.paperGraphUnderstand()).contains("paperGraphUnderstand");
    }

    private void assertNodes(String raw, String... expectedTypes) {
        Map<String, Object> parsed = parse(raw);
        assertThat(nodes(parsed)).isNotEmpty();
        assertThat(nodes(parsed)).extracting(node -> node.get("knowledgeType"))
                .contains(expectedTypes);
        for (Map<String, Object> node : nodes(parsed)) {
            assertThat(node).containsKeys("key", "title", "content", "evidence");
            List<Map<String, Object>> evidence = listOfMaps(node.get("evidence"));
            assertThat(evidence).isNotEmpty();
            assertThat(evidence.get(0)).containsKey("evidenceText");
        }
    }

    private Map<String, Object> parse(String raw) {
        Map<?, ?> parsed = JsonUtils.fromJson(raw, Map.class);
        assertThat(parsed).isNotNull();
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> nodes(Map<String, Object> map) {
        return ((List<Object>) map.get("nodes")).stream()
                .map(item -> {
                    Map<String, Object> node = new java.util.LinkedHashMap<>();
                    ((Map<?, ?>) item).forEach((key, value) -> node.put(String.valueOf(key), value));
                    return node;
                }).toList();
    }

    private List<Map<String, Object>> listOfMaps(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(item -> {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            if (item instanceof Map<?, ?> raw) {
                raw.forEach((key, val) -> map.put(String.valueOf(key), val));
            }
            return map;
        }).toList();
    }
}
