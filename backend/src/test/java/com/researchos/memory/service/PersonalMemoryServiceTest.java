package com.researchos.memory.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.memory.dto.MemoryCreateRequest;
import com.researchos.memory.dto.MemoryUpdateRequest;
import com.researchos.memory.mapper.MemoryFeedbackMapper;
import com.researchos.memory.mapper.UserMemoryMapper;
import com.researchos.memory.model.MemoryFeedback;
import com.researchos.memory.model.UserMemory;
import com.researchos.project.ProjectAccessGuard;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 个人记忆用例测试：新增/编辑校验、归属隔离（40300/40400）、启停与软删写反馈、项目范围校验。
 */
class PersonalMemoryServiceTest {

    private final UserMemoryMapper memoryMapper = mock(UserMemoryMapper.class);
    private final MemoryFeedbackMapper feedbackMapper = mock(MemoryFeedbackMapper.class);
    private final ProjectAccessGuard projectAccessGuard = mock(ProjectAccessGuard.class);
    private final AuditService auditService = mock(AuditService.class);
    private final PersonalMemoryService service = new PersonalMemoryService(memoryMapper, feedbackMapper,
            projectAccessGuard, auditService);

    private final UserMemory stored = new UserMemory();
    private UserMemory lastInserted;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "unit-test");
        assistant.setCurrentNamespace("unit-test");
        TableInfoHelper.initTableInfo(assistant, UserMemory.class);
    }

    @BeforeEach
    void setUp() {
        stored.setId(10L);
        stored.setUserId(1L);
        stored.setMemoryType("ANSWER_PREFERENCE");
        stored.setScope("GLOBAL");
        stored.setContent("回答先给结论");
        stored.setStatus("ACTIVE");
        stored.setSourceType("MANUAL");
        stored.setPriority(50);
        stored.setUseCount(0);
        stored.setVersion(0);
        stored.setDeleted(0L);

        lastInserted = null;
        when(memoryMapper.insert(any(UserMemory.class))).thenAnswer(invocation -> {
            UserMemory row = invocation.getArgument(0);
            row.setId(10L);
            row.setCreatedAt(java.time.LocalDateTime.now());
            lastInserted = row;
            return 1;
        });
        when(memoryMapper.selectById(10L)).thenAnswer(invocation ->
                lastInserted != null ? lastInserted : stored);
    }

    @Test
    void createShouldDefaultScopePriorityAndRecordConfirmFeedback() {
        var response = service.create(1L, "USER",
                new MemoryCreateRequest("ANSWER_PREFERENCE", null, null, null, "  回答先给结论  ", null));

        assertThat(response.scope()).isEqualTo("GLOBAL");
        assertThat(response.priority()).isEqualTo(50);
        assertThat(response.status()).isEqualTo("ACTIVE");
        assertThat(response.sourceType()).isEqualTo("MANUAL");
        ArgumentCaptor<UserMemory> memoryCaptor = ArgumentCaptor.forClass(UserMemory.class);
        verify(memoryMapper).insert(memoryCaptor.capture());
        assertThat(memoryCaptor.getValue().getContent()).isEqualTo("回答先给结论");
        assertThat(memoryCaptor.getValue().getUserId()).isEqualTo(1L);

        ArgumentCaptor<MemoryFeedback> feedbackCaptor = ArgumentCaptor.forClass(MemoryFeedback.class);
        verify(feedbackMapper).insert(feedbackCaptor.capture());
        assertThat(feedbackCaptor.getValue().getAction()).isEqualTo("CONFIRM");
        assertThat(feedbackCaptor.getValue().getMemoryId()).isEqualTo(10L);
        assertThat(feedbackCaptor.getValue().getAfterContent()).isEqualTo("回答先给结论");
    }

    @Test
    void createShouldRejectInvalidTypeOrOverlongContent() {
        assertCode(() -> service.create(1L, "USER",
                new MemoryCreateRequest("UNKNOWN", "GLOBAL", null, null, "内容", null)),
                ResultCode.PARAM_INVALID);
        String tooLong = "长".repeat(1001);
        assertCode(() -> service.create(1L, "USER",
                new MemoryCreateRequest("ANSWER_PREFERENCE", "GLOBAL", null, null, tooLong, null)),
                ResultCode.PARAM_INVALID);
        assertCode(() -> service.create(1L, "USER",
                new MemoryCreateRequest("ANSWER_PREFERENCE", "GLOBAL", null, null, "  ", null)),
                ResultCode.PARAM_INVALID);
        verify(memoryMapper, never()).insert(any(UserMemory.class));
    }

    @Test
    void projectScopeShouldRequireProjectAndAccessGuard() {
        assertCode(() -> service.create(1L, "USER",
                new MemoryCreateRequest("PROJECT_CONTEXT", "PROJECT", null, null, "项目上下文", null)),
                ResultCode.PARAM_INVALID);
        verify(projectAccessGuard, never()).require(anyLong(), anyLong(), anyString());

        when(projectAccessGuard.require(94L, 1L, "USER")).thenReturn(new com.researchos.project.Project());
        var response = service.create(1L, "USER",
                new MemoryCreateRequest("PROJECT_CONTEXT", "PROJECT", 94L, null, "项目上下文", null));
        assertThat(response.scope()).isEqualTo("PROJECT");
        assertThat(response.projectId()).isEqualTo(94L);
        verify(projectAccessGuard).require(94L, 1L, "USER");
    }

    @Test
    void taskTypeScopeShouldRequireValidTaskType() {
        assertCode(() -> service.create(1L, "USER",
                new MemoryCreateRequest("BEHAVIOR_RULE", "TASK_TYPE", null, null, "规则", null)),
                ResultCode.PARAM_INVALID);
        assertCode(() -> service.create(1L, "USER",
                new MemoryCreateRequest("BEHAVIOR_RULE", "TASK_TYPE", null, "UNKNOWN", "规则", null)),
                ResultCode.PARAM_INVALID);
        var response = service.create(1L, "USER",
                new MemoryCreateRequest("BEHAVIOR_RULE", "TASK_TYPE", null, "translate", "翻译保留英文术语", null));
        assertThat(response.scope()).isEqualTo("TASK_TYPE");
    }

    @Test
    void otherUsersMemoryShouldBeForbiddenAndMissingNotFound() {
        assertCode(() -> service.update(10L, 2L, "USER", new MemoryUpdateRequest(null, null, null, null, "改", null)),
                ResultCode.FORBIDDEN);
        assertCode(() -> service.delete(10L, 2L), ResultCode.FORBIDDEN);
        assertCode(() -> service.feedbacks(10L, 2L), ResultCode.FORBIDDEN);

        when(memoryMapper.selectById(99L)).thenReturn(null);
        assertCode(() -> service.disable(99L, 1L), ResultCode.NOT_FOUND);
        UserMemory deleted = new UserMemory();
        deleted.setId(98L);
        deleted.setUserId(1L);
        deleted.setDeleted(98L);
        when(memoryMapper.selectById(98L)).thenReturn(deleted);
        assertCode(() -> service.enable(98L, 1L), ResultCode.NOT_FOUND);
    }

    @Test
    void updateShouldWriteEditFeedbackWithBeforeAndAfter() {
        stored.setScope("GLOBAL");
        when(memoryMapper.selectById(10L)).thenReturn(stored);
        var response = service.update(10L, 1L, "USER",
                new MemoryUpdateRequest(null, null, null, null, "回答先给结论再列依据", null));

        assertThat(response).isNotNull();
        verify(memoryMapper).update(isNull(), any());
        ArgumentCaptor<MemoryFeedback> captor = ArgumentCaptor.forClass(MemoryFeedback.class);
        verify(feedbackMapper).insert(captor.capture());
        assertThat(captor.getValue().getAction()).isEqualTo("EDIT");
        assertThat(captor.getValue().getBeforeContent()).isEqualTo("回答先给结论");
        assertThat(captor.getValue().getAfterContent()).isEqualTo("回答先给结论再列依据");
    }

    @Test
    void disableAndEnableShouldBeIdempotentAndRecordFeedback() {
        service.disable(10L, 1L);
        ArgumentCaptor<MemoryFeedback> captor = ArgumentCaptor.forClass(MemoryFeedback.class);
        verify(feedbackMapper).insert(captor.capture());
        assertThat(captor.getValue().getAction()).isEqualTo("DISABLE");

        stored.setStatus("DISABLED");
        service.disable(10L, 1L);
        // 已停用时不重复写反馈
        verify(feedbackMapper).insert(any(MemoryFeedback.class));

        service.enable(10L, 1L);
        ArgumentCaptor<MemoryFeedback> enableCaptor = ArgumentCaptor.forClass(MemoryFeedback.class);
        verify(feedbackMapper, org.mockito.Mockito.times(2)).insert(enableCaptor.capture());
        assertThat(enableCaptor.getAllValues().get(1).getAction()).isEqualTo("ENABLE");
    }

    @Test
    void deleteShouldSoftDeleteWithRowIdAndRecordDeleteFeedback() {
        service.delete(10L, 1L);

        verify(memoryMapper).update(isNull(), any());
        ArgumentCaptor<MemoryFeedback> captor = ArgumentCaptor.forClass(MemoryFeedback.class);
        verify(feedbackMapper).insert(captor.capture());
        assertThat(captor.getValue().getAction()).isEqualTo("DELETE");
        assertThat(captor.getValue().getMemoryId()).isEqualTo(10L);
        assertThat(captor.getValue().getBeforeContent()).isEqualTo("回答先给结论");
    }

    private void assertCode(Runnable action, ResultCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getResultCode())
                .isEqualTo(expected);
    }
}
