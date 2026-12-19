package com.researchos.memory.service;

import com.researchos.memory.service.MemoryExtractionService.CandidateDraft;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 候选记忆规则提炼纯规则测试：长期标记识别、一次性指令与问句排除、敏感信息排除、
 * 类型归类、任务类型与项目范围判定。规则不依赖数据库与模型。
 */
class MemoryExtractionServiceTest {

    @Test
    void longTermAnswerPreferenceShouldBecomeCandidate() {
        CandidateDraft draft = MemoryExtractionService.analyze("以后回答都先给结论，再列依据", null);

        assertThat(draft).isNotNull();
        assertThat(draft.memoryType()).isEqualTo("ANSWER_PREFERENCE");
        assertThat(draft.scope()).isEqualTo("GLOBAL");
        assertThat(draft.content()).isEqualTo("回答都先给结论，再列依据");
    }

    @Test
    void longTermMarkerShouldClassifyResearchPreference() {
        CandidateDraft draft = MemoryExtractionService.analyze("记住我偏好实验设计要关注可复现性", null);

        assertThat(draft).isNotNull();
        assertThat(draft.memoryType()).isEqualTo("RESEARCH_PREFERENCE");
        assertThat(draft.content()).contains("实验设计");
    }

    @Test
    void unifiedRuleShouldClassifyBehaviorRule() {
        CandidateDraft draft = MemoryExtractionService.analyze("推断关系统一标 INFERRED", null);

        assertThat(draft).isNotNull();
        assertThat(draft.memoryType()).isEqualTo("BEHAVIOR_RULE");
    }

    @Test
    void projectContextShouldBindProjectScopeWhenProjectPresent() {
        CandidateDraft bound = MemoryExtractionService.analyze("以后本项目重点关注检索增强生成方法", 94L);
        CandidateDraft global = MemoryExtractionService.analyze("以后本项目重点关注检索增强生成方法", null);

        assertThat(bound).isNotNull();
        assertThat(bound.memoryType()).isEqualTo("PROJECT_CONTEXT");
        assertThat(bound.scope()).isEqualTo("PROJECT");
        assertThat(global).isNotNull();
        assertThat(global.scope()).isEqualTo("GLOBAL");
    }

    @Test
    void translatePreferenceShouldBindTaskTypeScope() {
        CandidateDraft draft = MemoryExtractionService.analyze("以后翻译都要保留英文术语", null);

        assertThat(draft).isNotNull();
        assertThat(draft.scope()).isEqualTo("TASK_TYPE");
        assertThat(draft.taskType()).isEqualTo("TRANSLATE");
    }

    @Test
    void oneTimeInstructionShouldBeExcluded() {
        assertThat(MemoryExtractionService.analyze("这次回答简短一点", null)).isNull();
        assertThat(MemoryExtractionService.analyze("先给结论，之后再展开", null)).isNull();
        assertThat(MemoryExtractionService.analyze("暂时先不要引用文献", null)).isNull();
    }

    @Test
    void questionAndPlainTextShouldBeExcluded() {
        assertThat(MemoryExtractionService.analyze("以后回答要不要先给结论？", null)).isNull();
        assertThat(MemoryExtractionService.analyze("以后是否都先给结论", null)).isNull();
        assertThat(MemoryExtractionService.analyze("请帮我总结这篇论文", null)).isNull();
        assertThat(MemoryExtractionService.analyze("", null)).isNull();
        assertThat(MemoryExtractionService.analyze(null, null)).isNull();
    }

    @Test
    void sensitiveInformationShouldBeExcluded() {
        assertThat(MemoryExtractionService.analyze("以后用 test@example.com 登录", null)).isNull();
        assertThat(MemoryExtractionService.analyze("以后记住我的手机号 13800138000", null)).isNull();
        assertThat(MemoryExtractionService.analyze("以后默认使用密钥 sk-abcdef123456", null)).isNull();
    }

    @Test
    void normalizedHashShouldIgnoreSpaceAndCase() {
        assertThat(MemoryExtractionService.normalizeForHash("  Answer   With   Table "))
                .isEqualTo("answer with table");
        assertThat(MemoryExtractionService.normalizeForHash("回答 先给结论"))
                .isEqualTo(MemoryExtractionService.normalizeForHash("回答  先给结论"));
    }
}
