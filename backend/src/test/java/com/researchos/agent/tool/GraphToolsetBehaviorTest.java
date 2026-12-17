package com.researchos.agent.tool;

import com.researchos.graph.GraphExplorationService;
import com.researchos.graph.KnowledgeGraphService;
import com.researchos.graph.dto.GraphEdgeResponse;
import com.researchos.graph.dto.GraphNodeResponse;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeMatcher;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 图谱工具行为：跨项目拒绝、未知关系类型透传、名称解析与缺参失败。
 */
class GraphToolsetBehaviorTest {

    private final KnowledgeGraphService graphService = mock(KnowledgeGraphService.class);
    private final GraphExplorationService explorationService = mock(GraphExplorationService.class);
    private final KnowledgeMatcher knowledgeMatcher = mock(KnowledgeMatcher.class);
    private final KnowledgeItemMapper itemMapper = mock(KnowledgeItemMapper.class);
    private final KnowledgeSourceMapper sourceMapper = mock(KnowledgeSourceMapper.class);
    private final GraphToolset toolset = new GraphToolset(graphService, explorationService,
            knowledgeMatcher, itemMapper, sourceMapper);
    private final ToolContext context = new ToolContext(1L, 10L, 20L, "USER", "问题");

    @Test
    void shouldRejectEntityFromAnotherProject() {
        KnowledgeItem item = item(5L, 99L);
        when(itemMapper.selectById(5L)).thenReturn(item);

        ToolResult result = invoke("get_entity_neighborhood", Map.of("knowledgeId", 5L));

        assertThat(result.error()).isNotNull();
        assertThat(result.summary().get("error")).isEqualTo("未在当前项目找到匹配实体");
    }

    @Test
    void shouldKeepUnknownRelationTypeAndEvidence() {
        KnowledgeItem center = item(5L, 10L);
        when(itemMapper.selectById(5L)).thenReturn(center);
        GraphNodeResponse node = new GraphNodeResponse(5L, "A", "METHOD", "APPROVED",
                BigDecimal.valueOf(0.9), 2, 1, false);
        GraphEdgeResponse edge = new GraphEdgeResponse(7L, 5L, 6L, "AUTHOR_DEFINED", "作者自定义关系",
                "MANUAL", "APPROVED", BigDecimal.valueOf(0.8), "原文依据", 3L, "证据原文",
                5, 9L, "EXPLICIT", false);
        when(graphService.graph(anyLong(), anyLong(), anyString(), any())).thenReturn(
                new KnowledgeGraphResponse(List.of(node), List.of(edge), null, "overview", Map.of(), false));

        ToolResult result = invoke("get_entity_neighborhood", Map.of("knowledgeId", 5L));

        assertThat(result.error()).isNull();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> edges = (List<Map<String, Object>>) result.data().get("edges");
        assertThat(edges).hasSize(1);
        assertThat(edges.get(0))
                .containsEntry("relationType", "AUTHOR_DEFINED")
                .containsEntry("label", "作者自定义关系")
                .containsEntry("paperId", 3L)
                .containsEntry("pageNumber", 5);
    }

    @Test
    void shouldResolveEntityByTopRelatedName() {
        KnowledgeItem item = item(8L, 10L);
        when(knowledgeMatcher.match(10L, "Transformer", 3)).thenReturn(
                List.of(new KnowledgeMatcher.Match(item, 0.75)));
        KnowledgeSource source = new KnowledgeSource();
        source.setId(11L);
        source.setKnowledgeId(8L);
        source.setPaperId(3L);
        source.setChunkId(9L);
        source.setPageNumber(2);
        source.setEvidenceText("原文证据");
        source.setDeleted(0L);
        when(sourceMapper.selectList(any())).thenReturn(List.of(source));

        ToolResult result = invoke("list_entity_evidence", Map.of("entityName", "Transformer"));

        assertThat(result.error()).isNull();
        assertThat(result.summary()).containsEntry("knowledgeId", 8L).containsEntry("count", 1);
    }

    @Test
    void shouldFailWhenRelationIdMissing() {
        ToolResult result = invoke("get_relation_detail", Map.of());

        assertThat(result.error()).isEqualTo("缺少 relationId");
    }

    private ToolResult invoke(String name, Map<String, Object> args) {
        AgentTool tool = toolset.tools().stream()
                .filter(candidate -> candidate.name().equals(name))
                .findFirst()
                .orElseThrow();
        return tool.executor().apply(context, args);
    }

    private KnowledgeItem item(Long id, Long projectId) {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(id);
        item.setProjectId(projectId);
        item.setTitle("Transformer");
        item.setKnowledgeType("METHOD");
        item.setDeleted(0L);
        return item;
    }
}
