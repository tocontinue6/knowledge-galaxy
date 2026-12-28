package com.researchos.agent.task;

import com.researchos.agent.evidence.EvidenceProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 任务策略注册表：默认映射与现网行为一致，HYPOTHESIS 与执行控制由服务端策略决定。
 */
class TaskStrategyRegistryTest {

    private final EvidenceProperties evidenceProperties = new EvidenceProperties();
    private final TaskStrategyRegistry registry = new TaskStrategyRegistry(evidenceProperties);

    private TaskClassification classification(TaskType type) {
        return new TaskClassification(type, List.of(), "目标", "MEDIUM",
                ClassificationSource.RULE, ClassificationStatus.SUCCESS, null);
    }

    @Test
    void planModesMatchCurrentBehavior() {
        assertThat(registry.resolve(classification(TaskType.QA)).planMode())
                .isEqualTo(PlanMode.MODEL_FIRST);
        assertThat(registry.resolve(classification(TaskType.RESEARCH_EXPLORATION)).planMode())
                .isEqualTo(PlanMode.MODEL_FIRST);
        assertThat(registry.resolve(classification(TaskType.PROJECT_ASSISTANCE)).planMode())
                .isEqualTo(PlanMode.MODEL_FIRST);
        assertThat(registry.resolve(classification(TaskType.KNOWLEDGE_OPERATION)).planMode())
                .isEqualTo(PlanMode.MODEL_FIRST);
        // 与现网 COMPARE / LITERATURE_ANALYSIS 强制规则计划保持一致
        assertThat(registry.resolve(classification(TaskType.PAPER_COMPARE)).planMode())
                .isEqualTo(PlanMode.RULE_ONLY);
        assertThat(registry.resolve(classification(TaskType.LITERATURE_REVIEW)).planMode())
                .isEqualTo(PlanMode.RULE_ONLY);
        assertThat(registry.resolve(classification(TaskType.PAPER_ANALYSIS)).planMode())
                .isEqualTo(PlanMode.RULE_ONLY);
    }

    @Test
    void evidenceProfileMatchesCurrentDefaults() {
        EvidenceBudgetProfile profile = registry.resolve(classification(TaskType.QA)).evidenceProfile();
        assertThat(profile.taskType()).isEqualTo("QA");
        assertThat(profile.maxTotalChars()).isEqualTo(6000);
        assertThat(profile.maxChunkChars()).isEqualTo(2400);
        assertThat(profile.maxRelationChars()).isEqualTo(1800);
        assertThat(profile.maxKnowledgeChars()).isEqualTo(1200);
        assertThat(profile.maxRelationEvidenceChars()).isEqualTo(600);
        assertThat(profile.minHits()).isEqualTo(1);
        assertThat(profile.minScore()).isEqualTo(0.02);
    }

    @Test
    void hypothesisAllowedOnlyForExploration() {
        assertThat(registry.resolve(classification(TaskType.RESEARCH_EXPLORATION))
                .answerPolicy().allowHypothesis()).isTrue();
        assertThat(registry.resolve(classification(TaskType.QA)).answerPolicy().allowHypothesis())
                .isFalse();
        assertThat(registry.resolve(classification(TaskType.PAPER_COMPARE))
                .answerPolicy().allowHypothesis()).isFalse();
        // 一期引用上限保持现网 3 条
        assertThat(registry.resolve(classification(TaskType.QA)).answerPolicy().maxCitations())
                .isEqualTo(3);
    }

    @Test
    void taskPoliciesAreServerDecided() {
        assertThat(registry.taskPolicy(TaskType.QA).requiresOriginalEvidence()).isTrue();
        assertThat(registry.taskPolicy(TaskType.PAPER_COMPARE).requiresOriginalEvidence()).isTrue();
        assertThat(registry.taskPolicy(TaskType.PROJECT_ASSISTANCE).requiresOriginalEvidence()).isFalse();
        assertThat(registry.taskPolicy(TaskType.SELECTION_ASK).allowsGraphEvidence()).isFalse();
        assertThat(registry.taskPolicy(TaskType.QA).allowsGraphEvidence()).isTrue();
    }

    @Test
    void executionPolicyComputedFromTaskType() {
        assertThat(registry.executionPolicy(TaskType.KNOWLEDGE_OPERATION).riskLevel()).isEqualTo("L2");
        assertThat(registry.executionPolicy(TaskType.KNOWLEDGE_OPERATION).requiresUserConfirmation())
                .isTrue();
        assertThat(registry.executionPolicy(TaskType.QA).riskLevel()).isEqualTo("L0");
        assertThat(registry.executionPolicy(TaskType.QA).requiresUserConfirmation()).isFalse();
    }
}
