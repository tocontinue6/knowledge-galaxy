package com.researchos.memory.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.researchos.annotation.PaperAnnotation;
import com.researchos.annotation.mapper.PaperAnnotationMapper;
import com.researchos.memory.dto.MemoryInjection;
import com.researchos.memory.mapper.UserMemoryMapper;
import com.researchos.memory.model.UserMemory;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 记忆上下文装配测试：任务类型注入边界、项目隔离、任务类型作用范围、类型权重排序、
 * 相似去重、预算截断、批注参考块与使用记录。
 */
class MemoryContextServiceTest {

    private final UserMemoryMapper memoryMapper = mock(UserMemoryMapper.class);
    private final PersonalMemoryService personalMemoryService = mock(PersonalMemoryService.class);
    private final PaperAnnotationMapper annotationMapper = mock(PaperAnnotationMapper.class);
    private final MemoryContextService service = new MemoryContextService(memoryMapper,
            personalMemoryService, annotationMapper);

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "unit-test");
        assistant.setCurrentNamespace("unit-test");
        TableInfoHelper.initTableInfo(assistant, UserMemory.class);
        TableInfoHelper.initTableInfo(assistant, PaperAnnotation.class);
    }

    @Test
    void qaShouldInjectAllTypesOrderedByTypeWeight() {
        List<UserMemory> candidates = List.of(
                memory(1L, "ANSWER_PREFERENCE", "GLOBAL", null, null, "回答先给结论", 100),
                memory(2L, "RESEARCH_PREFERENCE", "GLOBAL", null, null, "关注实验可复现性", 90),
                memory(3L, "BEHAVIOR_RULE", "GLOBAL", null, null, "低置信度先展示草稿", 80),
                memory(4L, "PROJECT_CONTEXT", "PROJECT", 94L, null, "本项目重点关注检索增强生成", 50));

        List<UserMemory> selected = MemoryContextService.selectForTask(candidates, "QA", 94L);

        assertThat(selected).extracting(UserMemory::getId).containsExactly(4L, 3L, 2L, 1L);
    }

    @Test
    void translateShouldOnlyInjectExpressionPreference() {
        List<UserMemory> candidates = List.of(
                memory(1L, "ANSWER_PREFERENCE", "GLOBAL", null, null, "回答先给结论", 50),
                memory(2L, "RESEARCH_PREFERENCE", "GLOBAL", null, null, "关注实验可复现性", 50),
                memory(3L, "BEHAVIOR_RULE", "GLOBAL", null, null, "推断关系统一标注", 50),
                memory(4L, "PROJECT_CONTEXT", "GLOBAL", null, null, "项目关注检索增强生成", 50));

        List<UserMemory> selected = MemoryContextService.selectForTask(candidates, "TRANSLATE", null);

        assertThat(selected).extracting(UserMemory::getId).containsExactly(1L);
    }

    @Test
    void summarizeShouldInjectAnswerAndResearchPreferencesOnly() {
        List<UserMemory> candidates = List.of(
                memory(1L, "ANSWER_PREFERENCE", "GLOBAL", null, null, "回答先给结论", 50),
                memory(2L, "RESEARCH_PREFERENCE", "GLOBAL", null, null, "关注实验可复现性", 50),
                memory(3L, "BEHAVIOR_RULE", "GLOBAL", null, null, "推断关系统一标注", 50),
                memory(4L, "PROJECT_CONTEXT", "GLOBAL", null, null, "项目关注检索增强生成", 50));

        List<UserMemory> selected = MemoryContextService.selectForTask(candidates, "SUMMARIZE", null);

        assertThat(selected).extracting(UserMemory::getId).containsExactly(2L, 1L);
    }

    @Test
    void projectMemoriesShouldNotLeakAcrossProjects() {
        List<UserMemory> candidates = List.of(
                memory(1L, "ANSWER_PREFERENCE", "GLOBAL", null, null, "回答先给结论", 50),
                memory(2L, "PROJECT_CONTEXT", "PROJECT", 94L, null, "项目 A 关注检索增强生成", 50));

        assertThat(MemoryContextService.selectForTask(candidates, "QA", 94L))
                .extracting(UserMemory::getId).containsExactly(2L, 1L);
        assertThat(MemoryContextService.selectForTask(candidates, "QA", 95L))
                .extracting(UserMemory::getId).containsExactly(1L);
        assertThat(MemoryContextService.selectForTask(candidates, "QA", null))
                .extracting(UserMemory::getId).containsExactly(1L);
    }

    @Test
    void taskTypeMemoryShouldMatchOnlySameTaskType() {
        List<UserMemory> candidates = List.of(
                memory(1L, "ANSWER_PREFERENCE", "TASK_TYPE", null, "TRANSLATE", "翻译保留英文术语", 50));

        assertThat(MemoryContextService.selectForTask(candidates, "QA", null)).isEmpty();
        assertThat(MemoryContextService.selectForTask(candidates, "SUMMARIZE", null)).isEmpty();
        assertThat(MemoryContextService.selectForTask(candidates, "TRANSLATE", null))
                .extracting(UserMemory::getId).containsExactly(1L);
    }

    @Test
    void similarContentShouldKeepHigherPriorityOne() {
        List<UserMemory> candidates = List.of(
                memory(1L, "ANSWER_PREFERENCE", "GLOBAL", null, null, "回答先给结论，再列依据", 100),
                memory(2L, "PROJECT_CONTEXT", "GLOBAL", null, null, "回答先给结论", 50));

        List<UserMemory> selected = MemoryContextService.selectForTask(candidates, "QA", null);

        assertThat(selected).extracting(UserMemory::getId).containsExactly(2L);
    }

    @Test
    void budgetShouldLimitCountAndTruncateEachItem() {
        List<UserMemory> candidates = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            candidates.add(memory((long) i, "ANSWER_PREFERENCE", "GLOBAL", null, null,
                    "偏好内容" + i + "号" + "长".repeat(150), 50));
        }

        List<UserMemory> selected = MemoryContextService.selectForTask(candidates, "QA", null);
        String block = MemoryContextService.buildBlock(selected);

        // 每条截断 120 字后单行约 130 字，800 字预算下只能容纳部分条目，超出按优先级丢弃
        assertThat(selected.size()).isLessThanOrEqualTo(MemoryContextService.MAX_ITEMS);
        assertThat(selected).isNotEmpty();
        String[] lines = block.split("\n");
        assertThat(lines).hasSize(selected.size() + 1);
        for (int i = 1; i < lines.length; i++) {
            String content = lines[i].substring(lines[i].indexOf("] ") + 2);
            assertThat(content).hasSize(MemoryContextService.MAX_ITEM_CHARS);
        }
        int bodyChars = block.length() - MemoryContextService.MEMORY_HEADER.length();
        assertThat(bodyChars).isLessThanOrEqualTo(MemoryContextService.MAX_CHARS);
    }

    @Test
    void shortMemoriesShouldBeCappedAtEightItems() {
        List<UserMemory> candidates = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            candidates.add(memory((long) i, "ANSWER_PREFERENCE", "GLOBAL", null, null,
                    "偏好" + i + "号内容", 50));
        }

        List<UserMemory> selected = MemoryContextService.selectForTask(candidates, "QA", null);

        assertThat(selected).hasSize(MemoryContextService.MAX_ITEMS);
        assertThat(selected.get(0).getId()).isEqualTo(12L);
    }

    @Test
    void buildBlockShouldUseRequiredHeaderAndTypeLabels() {
        List<UserMemory> selected = List.of(
                memory(1L, "ANSWER_PREFERENCE", "GLOBAL", null, null, "回答先给结论，再列依据", 50),
                memory(2L, "RESEARCH_PREFERENCE", "GLOBAL", null, null, "关注实验设计与可复现性", 50));

        String block = MemoryContextService.buildBlock(selected);

        assertThat(block).startsWith("个人记忆（仅影响表达方式与工作习惯，不得作为科研事实、论文证据或引用依据）：");
        assertThat(block).contains("- [回答偏好] 回答先给结论，再列依据");
        assertThat(block).contains("- [科研偏好] 关注实验设计与可复现性");
    }

    @Test
    void annotationBlockShouldLimitCountAndTruncateText() {
        List<PaperAnnotation> rows = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            PaperAnnotation row = new PaperAnnotation();
            row.setPageNumber(i);
            row.setQuote("原文" + i + "号" + "引".repeat(150));
            row.setComment("批注" + i + "号" + "注".repeat(150));
            rows.add(row);
        }
        PaperAnnotation empty = new PaperAnnotation();
        empty.setPageNumber(9);
        empty.setQuote("  ");
        empty.setComment(null);
        rows.add(0, empty);

        String block = MemoryContextService.buildAnnotationBlock(rows);

        assertThat(block).startsWith("个人阅读批注（非科研证据，仅作上下文参考）：");
        String[] lines = block.split("\n");
        assertThat(lines).hasSize(MemoryContextService.MAX_ANNOTATIONS + 1);
        assertThat(block).contains("- 第1页「");
        assertThat(block).doesNotContain("第6页");
        assertThat(block).doesNotContain("第9页");
        // quote 与 comment 各自截断到 120 字
        assertThat(block).doesNotContain("引".repeat(121));
        assertThat(block).doesNotContain("注".repeat(121));
    }

    @Test
    void assembleShouldRecordUseFeedbackAndReturnUsedIds() {
        UserMemory active = memory(7L, "ANSWER_PREFERENCE", "GLOBAL", null, null, "回答先给结论", 50);
        when(memoryMapper.selectList(any())).thenReturn(List.of(active));
        PaperAnnotation annotation = new PaperAnnotation();
        annotation.setPageNumber(3);
        annotation.setQuote("关键结论");
        annotation.setComment("重点核对");
        when(annotationMapper.selectList(any())).thenReturn(List.of(annotation));

        MemoryInjection injection = service.assemble(1L, 94L, "QA");

        assertThat(injection.block()).contains("- [回答偏好] 回答先给结论");
        assertThat(injection.memoryIds()).containsExactly(7L);
        verify(memoryMapper).update(isNull(), any());
        verify(personalMemoryService).recordFeedback(eq(1L), eq(7L), isNull(), eq("USE"), isNull(),
                eq("回答先给结论"), eq("QA"));

        String annotationBlock = service.annotationBlock(1L, 55L);
        assertThat(annotationBlock).contains("个人阅读批注（非科研证据").contains("第3页").contains("关键结论");
        assertThat(service.annotationBlock(1L, null)).isEmpty();
    }

    private UserMemory memory(Long id, String type, String scope, Long projectId, String taskType,
                              String content, int priority) {
        UserMemory memory = new UserMemory();
        memory.setId(id);
        memory.setUserId(1L);
        memory.setMemoryType(type);
        memory.setScope(scope);
        memory.setProjectId(projectId);
        memory.setTaskType(taskType);
        memory.setContent(content);
        memory.setStatus("ACTIVE");
        memory.setPriority(priority);
        memory.setDeleted(0L);
        return memory;
    }
}
