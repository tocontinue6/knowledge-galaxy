package com.researchos.agent.task;

import com.researchos.agent.tool.IntentDetector;
import com.researchos.model.ModelClient;
import com.researchos.model.PromptTemplates;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 任务分类：规则映射、复杂度弱信号、模型辅助开关、超时/异常/非法输出处理与策略边界。
 */
class TaskClassifierTest {

    private final PromptTemplates promptTemplates = new PromptTemplates();
    private final IntentDetector intentDetector = new IntentDetector();

    private DefaultTaskClassifier classifier(boolean modelAssistEnabled) {
        TaskClassificationProperties properties = new TaskClassificationProperties();
        properties.setModelAssistEnabled(modelAssistEnabled);
        return new DefaultTaskClassifier(properties, promptTemplates, intentDetector);
    }

    private TaskClassificationRequest request(String message, String agentType, boolean hasSelection,
                                              Long paperId, String conversationType) {
        return new TaskClassificationRequest(message, conversationType, 10L, paperId, List.of(),
                hasSelection, agentType, Map.of());
    }

    private TaskClassificationRequest qaRequest(String message) {
        return request(message, IntentDetector.QA, false, null, "PROJECT");
    }

    @Test
    void selectionAskIsDecisiveWithoutModelCall() {
        AtomicInteger calls = new AtomicInteger();
        ModelClient client = (system, user) -> {
            calls.incrementAndGet();
            return "{\"taskType\":\"QA\"}";
        };
        ClassificationOutcome outcome = classifier(true).classify(
                request("请解释这一段 研究空白 并且 分析 为什么？", IntentDetector.SELECTION_ASK, true,
                        null, "PAPER"),
                new TaskClassificationContext(client, false));

        assertThat(outcome.classification().taskType()).isEqualTo(TaskType.SELECTION_ASK);
        assertThat(outcome.classification().source()).isEqualTo(ClassificationSource.RULE);
        assertThat(outcome.classification().status()).isEqualTo(ClassificationStatus.SUCCESS);
        assertThat(outcome.classification().degradedReason()).isNull();
        assertThat(calls).hasValue(0);
    }

    @Test
    void ruleCluesMapToTaskTypes() {
        DefaultTaskClassifier classifier = classifier(true);
        TaskClassificationContext context = new TaskClassificationContext((s, u) -> "{}", false);

        assertThat(classifier.classify(request("保存这条结论到知识库", IntentDetector.KNOWLEDGE_WRITE,
                false, null, "PROJECT"), context).classification().taskType())
                .isEqualTo(TaskType.KNOWLEDGE_OPERATION);
        assertThat(classifier.classify(request("查看任务状态", IntentDetector.TASK_STATUS,
                false, null, "PROJECT"), context).classification().taskType())
                .isEqualTo(TaskType.PROJECT_ASSISTANCE);
        assertThat(classifier.classify(request("对比这两篇论文", IntentDetector.COMPARE,
                false, null, "PROJECT"), context).classification().taskType())
                .isEqualTo(TaskType.PAPER_COMPARE);
        assertThat(classifier.classify(request("总结这篇论文", IntentDetector.LITERATURE_ANALYSIS,
                false, 5L, "PROJECT"), context).classification().taskType())
                .isEqualTo(TaskType.PAPER_ANALYSIS);
        assertThat(classifier.classify(request("总结这些文献", IntentDetector.LITERATURE_ANALYSIS,
                false, null, "GLOBAL"), context).classification().taskType())
                .isEqualTo(TaskType.LITERATURE_REVIEW);
        assertThat(classifier.classify(request("生成摘要", "DOCUMENT_SUMMARY",
                false, null, "PROJECT"), context).classification().taskType())
                .isEqualTo(TaskType.DOCUMENT_ACTION);
    }

    @Test
    void simpleQuestionStaysQaWithoutModelCall() {
        AtomicInteger calls = new AtomicInteger();
        ModelClient client = (system, user) -> {
            calls.incrementAndGet();
            return "{\"taskType\":\"QA\"}";
        };
        ClassificationOutcome outcome = classifier(true).classify(qaRequest("这篇论文的标题是什么？"),
                new TaskClassificationContext(client, false));

        assertThat(outcome.classification().taskType()).isEqualTo(TaskType.QA);
        assertThat(outcome.classification().source()).isEqualTo(ClassificationSource.RULE);
        assertThat(outcome.classification().status()).isEqualTo(ClassificationStatus.SUCCESS);
        assertThat(outcome.classification().complexity()).isEqualTo(DefaultTaskClassifier.COMPLEXITY_SIMPLE);
        assertThat(outcome.triggerSignals()).isEmpty();
        assertThat(calls).hasValue(0);
    }

    @Test
    void longButSimpleMessageDoesNotTriggerModelAssist() {
        AtomicInteger calls = new AtomicInteger();
        ModelClient client = (system, user) -> {
            calls.incrementAndGet();
            return "{\"taskType\":\"QA\"}";
        };
        String longSimple = "请简单说明这篇论文的标题是什么，"
                + "这是一段较长的补充文字用来描述背景但问题本身只是询问一个非常直接简单的基本信息字段"
                + "不涉及多目标连接也不包含模糊的研究意图词";
        ClassificationOutcome outcome = classifier(true).classify(qaRequest(longSimple),
                new TaskClassificationContext(client, false));

        assertThat(outcome.triggerSignals())
                .containsExactly(DefaultTaskClassifier.SIGNAL_LENGTH);
        assertThat(outcome.classification().complexity()).isEqualTo(DefaultTaskClassifier.COMPLEXITY_MEDIUM);
        assertThat(outcome.classification().source()).isEqualTo(ClassificationSource.RULE);
        assertThat(outcome.classification().status()).isEqualTo(ClassificationStatus.SUCCESS);
        assertThat(calls).hasValue(0);
    }

    @Test
    void modelAssistClassifiesFuzzyRequest() {
        List<String> prompts = new ArrayList<>();
        ModelClient client = (system, user) -> {
            prompts.add(user);
            return "{\"taskType\":\"RESEARCH_EXPLORATION\",\"subTasks\":[\"LITERATURE_REVIEW\"],"
                    + "\"objective\":\"探索研究空白\"}";
        };
        ClassificationOutcome outcome = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext(client, false));

        assertThat(outcome.triggerSignals()).contains(DefaultTaskClassifier.SIGNAL_FUZZY_INTENT);
        assertThat(outcome.classification().taskType()).isEqualTo(TaskType.RESEARCH_EXPLORATION);
        assertThat(outcome.classification().subTasks()).containsExactly(TaskType.LITERATURE_REVIEW);
        assertThat(outcome.classification().objective()).isEqualTo("探索研究空白");
        assertThat(outcome.classification().source()).isEqualTo(ClassificationSource.MODEL);
        assertThat(outcome.classification().status()).isEqualTo(ClassificationStatus.SUCCESS);
        assertThat(outcome.classification().degradedReason()).isNull();
        assertThat(prompts).hasSize(1);
        assertThat(outcome.promptChars()).isPositive();
        assertThat(outcome.completionChars()).isPositive();
    }

    @Test
    void multiSignalRequestIsComplex() {
        ModelClient client = (system, user) ->
                "{\"taskType\":\"RESEARCH_EXPLORATION\",\"subTasks\":[],\"objective\":\"查找文献并给出研究思路\"}";
        ClassificationOutcome outcome = classifier(true).classify(
                qaRequest("帮我查找相关文献并且给出研究思路"),
                new TaskClassificationContext(client, false));

        assertThat(outcome.triggerSignals())
                .contains(DefaultTaskClassifier.SIGNAL_MULTI_GOAL,
                        DefaultTaskClassifier.SIGNAL_FUZZY_INTENT);
        assertThat(outcome.classification().complexity()).isEqualTo(DefaultTaskClassifier.COMPLEXITY_COMPLEX);
        assertThat(outcome.classification().source()).isEqualTo(ClassificationSource.MODEL);
    }

    @Test
    void disabledModelAssistDegradesToRuleResult() {
        AtomicInteger calls = new AtomicInteger();
        ModelClient client = (system, user) -> {
            calls.incrementAndGet();
            return "{\"taskType\":\"RESEARCH_EXPLORATION\"}";
        };
        ClassificationOutcome outcome = classifier(false).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext(client, false));

        assertThat(outcome.classification().taskType()).isEqualTo(TaskType.QA);
        assertThat(outcome.classification().source()).isEqualTo(ClassificationSource.RULE);
        assertThat(outcome.classification().status()).isEqualTo(ClassificationStatus.DEGRADED);
        assertThat(outcome.classification().degradedReason()).isEqualTo(DegradedReason.MODEL_DISABLED);
        assertThat(outcome.promptChars()).isZero();
        assertThat(calls).hasValue(0);
    }

    @Test
    void offlineContextDegradesWithoutModelCall() {
        AtomicInteger calls = new AtomicInteger();
        ModelClient client = (system, user) -> {
            calls.incrementAndGet();
            return "{\"taskType\":\"RESEARCH_EXPLORATION\"}";
        };
        ClassificationOutcome outcome = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext(client, true));

        assertThat(outcome.classification().status()).isEqualTo(ClassificationStatus.DEGRADED);
        assertThat(outcome.classification().degradedReason()).isEqualTo(DegradedReason.MODEL_DISABLED);
        assertThat(calls).hasValue(0);
    }

    @Test
    void modelErrorDegrades() {
        ModelClient client = (system, user) -> {
            throw new IllegalStateException("boom");
        };
        ClassificationOutcome outcome = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext(client, false));

        assertThat(outcome.classification().status()).isEqualTo(ClassificationStatus.DEGRADED);
        assertThat(outcome.classification().degradedReason()).isEqualTo(DegradedReason.MODEL_ERROR);
        assertThat(outcome.classification().taskType()).isEqualTo(TaskType.QA);
    }

    @Test
    void invalidModelOutputDegrades() {
        ClassificationOutcome notJson = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext((s, u) -> "不是 JSON", false));
        assertThat(notJson.classification().degradedReason())
                .isEqualTo(DegradedReason.INVALID_MODEL_OUTPUT);

        ClassificationOutcome unknownType = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext((s, u) -> "{\"taskType\":\"UNKNOWN\"}", false));
        assertThat(unknownType.classification().degradedReason())
                .isEqualTo(DegradedReason.INVALID_MODEL_OUTPUT);
    }

    @Test
    void rejectedModelOutputDegrades() {
        // 入口类/写操作类任务不得由模型引入
        ClassificationOutcome selection = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext((s, u) -> "{\"taskType\":\"SELECTION_ASK\"}", false));
        assertThat(selection.classification().degradedReason())
                .isEqualTo(DegradedReason.MODEL_OUTPUT_REJECTED);

        ClassificationOutcome write = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext((s, u) -> "{\"taskType\":\"KNOWLEDGE_OPERATION\"}", false));
        assertThat(write.classification().degradedReason())
                .isEqualTo(DegradedReason.MODEL_OUTPUT_REJECTED);

        // 子任务包含主任务类型或入口类型均驳回
        ClassificationOutcome dupMain = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext((s, u) ->
                        "{\"taskType\":\"QA\",\"subTasks\":[\"QA\"]}", false));
        assertThat(dupMain.classification().degradedReason())
                .isEqualTo(DegradedReason.MODEL_OUTPUT_REJECTED);

        ClassificationOutcome badSub = classifier(true).classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext((s, u) ->
                        "{\"taskType\":\"QA\",\"subTasks\":[\"DOCUMENT_ACTION\"]}", false));
        assertThat(badSub.classification().degradedReason())
                .isEqualTo(DegradedReason.MODEL_OUTPUT_REJECTED);
    }

    @Test
    void timeoutDegrades() {
        TaskClassificationProperties properties = new TaskClassificationProperties();
        properties.setModelAssistEnabled(true);
        properties.setTimeoutMs(5L);
        DefaultTaskClassifier classifier = new DefaultTaskClassifier(properties, promptTemplates,
                intentDetector);
        ModelClient slowClient = (system, user) -> {
            try {
                Thread.sleep(40L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return "{\"taskType\":\"RESEARCH_EXPLORATION\"}";
        };
        ClassificationOutcome outcome = classifier.classify(
                qaRequest("这个方向还有哪些研究空白可以切入"),
                new TaskClassificationContext(slowClient, false));

        assertThat(outcome.classification().status()).isEqualTo(ClassificationStatus.DEGRADED);
        assertThat(outcome.classification().degradedReason()).isEqualTo(DegradedReason.MODEL_TIMEOUT);
        assertThat(outcome.classification().taskType()).isEqualTo(TaskType.QA);
    }

    @Test
    void modelCannotInjectPolicyFields() {
        ModelClient client = (system, user) ->
                "{\"taskType\":\"PAPER_COMPARE\",\"subTasks\":[],\"objective\":\"对比两篇论文\","
                        + "\"riskLevel\":\"L0\",\"requiresUserConfirmation\":false,"
                        + "\"toolName\":\"drop_everything\"}";
        ClassificationOutcome outcome = classifier(true).classify(
                qaRequest("请帮我对比这两篇文献并且给出差异"),
                new TaskClassificationContext(client, false));

        assertThat(outcome.classification().taskType()).isEqualTo(TaskType.PAPER_COMPARE);
        assertThat(outcome.classification().source()).isEqualTo(ClassificationSource.MODEL);
        // 契约记录中不存在风险/确认/工具字段，模型输出无法影响服务端执行策略
        assertThat(TaskClassification.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("taskType", "subTasks", "objective", "complexity", "source",
                        "status", "degradedReason");
    }
}
