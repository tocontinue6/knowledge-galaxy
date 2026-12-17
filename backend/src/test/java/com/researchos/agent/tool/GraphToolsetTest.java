package com.researchos.agent.tool;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 图谱工具集契约：6 个工具、全部只读、参数声明与上限正确。
 */
class GraphToolsetTest {

    private final GraphToolset toolset = new GraphToolset(null, null, null, null, null);

    @Test
    void shouldExposeSixReadOnlyTools() {
        List<AgentTool> tools = toolset.tools();

        assertThat(tools).extracting(AgentTool::name).containsExactly(
                "search_entities", "get_entity_neighborhood", "find_relation_paths",
                "get_relation_detail", "explore_cross_paper", "list_entity_evidence");
        assertThat(tools).allMatch(tool -> !tool.write() && !tool.requiresConfirmation());
    }

    @Test
    void searchEntitiesShouldRequireQueryAndCapLimit() {
        AgentTool tool = tool("search_entities");

        assertThat(param(tool, "query").required()).isTrue();
        assertThat(param(tool, "limit").min()).isEqualTo(1);
        assertThat(param(tool, "limit").max()).isEqualTo(10);
        assertThat(tool.maxCallsPerRun()).isEqualTo(2);
    }

    @Test
    void relationDetailShouldRequireRelationId() {
        AgentTool tool = tool("get_relation_detail");

        assertThat(param(tool, "relationId").required()).isTrue();
    }

    @Test
    void entityToolsShouldAcceptIdOrName() {
        for (String name : List.of("get_entity_neighborhood", "explore_cross_paper",
                "list_entity_evidence")) {
            AgentTool tool = tool(name);
            assertThat(tool.params()).extracting(ToolParam::name).contains("knowledgeId", "entityName");
            assertThat(param(tool, "knowledgeId").required()).isFalse();
            assertThat(param(tool, "entityName").required()).isFalse();
        }
    }

    @Test
    void pathToolShouldAcceptSourceAndTargetNames() {
        AgentTool tool = tool("find_relation_paths");

        assertThat(tool.params()).extracting(ToolParam::name)
                .contains("sourceId", "sourceName", "targetId", "targetName");
        assertThat(param(tool, "maxDepth").min()).isEqualTo(2);
        assertThat(param(tool, "maxDepth").max()).isEqualTo(4);
        assertThat(param(tool, "maxPaths").max()).isEqualTo(3);
    }

    private AgentTool tool(String name) {
        Map<String, AgentTool> byName = toolset.tools().stream()
                .collect(Collectors.toMap(AgentTool::name, Function.identity()));
        return byName.get(name);
    }

    private ToolParam param(AgentTool tool, String name) {
        return tool.params().stream()
                .filter(param -> param.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少参数声明：" + name));
    }
}
