package com.researchos.agent.tool;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 工具注册表：10 个既有工具 + 6 个图谱工具，名称唯一，写工具只有两个。
 */
class ToolRegistryTest {

    private final ToolRegistry registry = new ToolRegistry(null, null, null, null, null, null,
            new GraphToolset(null, null, null, null, null), null, null, null);

    @Test
    void shouldRegisterExistingAndGraphTools() {
        assertThat(registry.names()).hasSize(16)
                .contains("search_knowledge", "search_papers", "get_project_context",
                        "search_entities", "get_entity_neighborhood", "find_relation_paths",
                        "get_relation_detail", "explore_cross_paper", "list_entity_evidence");
    }

    @Test
    void writeToolsShouldOnlyBeTheTwoConfirmationTools() {
        assertThat(registry.tools()).filteredOn(AgentTool::write)
                .extracting(AgentTool::name)
                .containsExactlyInAnyOrder("create_knowledge_draft", "save_research_note");
        assertThat(registry.tools()).filteredOn(AgentTool::write)
                .allMatch(AgentTool::requiresConfirmation);
    }

    @Test
    void everyToolShouldDeclarePositiveCallLimit() {
        assertThat(registry.tools()).allMatch(tool -> tool.maxCallsPerRun() >= 1);
    }

    @Test
    void graphToolsShouldBeResolvableByName() {
        assertThat(registry.tool("search_entities")).isNotNull();
        assertThat(registry.tool("not_exists")).isNull();
    }
}
