package com.researchos.agent.dto;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RunContext 追加任务分类快照（可选字段）：历史构造器缺省为 null，后续合并不得丢失快照。
 */
class RunContextTest {

    private static final String SNAPSHOT = "{\"taskType\":\"QA\"}";

    @Test
    void withMergesShouldPreserveTaskClassification() {
        RunContext base = RunContext.EMPTY.withTaskClassification(SNAPSHOT);
        assertThat(base.taskClassification()).isEqualTo(SNAPSHOT);
        assertThat(base.withGlossary(List.of()).taskClassification()).isEqualTo(SNAPSHOT);
        assertThat(base.withAgentTrace("{}").taskClassification()).isEqualTo(SNAPSHOT);
        assertThat(base.withMemories(List.of(1L)).taskClassification()).isEqualTo(SNAPSHOT);
        assertThat(base.withArtifact("SUMMARY", 1L, "COMPLETED").taskClassification())
                .isEqualTo(SNAPSHOT);
    }

    @Test
    void legacyConstructorsDefaultSnapshotToNull() {
        RunContext legacy17 = new RunContext(null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null);
        assertThat(legacy17.taskClassification()).isNull();

        RunContext legacy19 = new RunContext(null, 5L, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, List.of(9L), "附加说明");
        assertThat(legacy19.taskClassification()).isNull();
        assertThat(legacy19.paperId()).isEqualTo(5L);
        assertThat(legacy19.contextNote()).isEqualTo("附加说明");
    }
}
