package com.researchos.memory.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.memory.dto.MemoryAcceptRequest;
import com.researchos.memory.dto.MemoryRejectRequest;
import com.researchos.memory.mapper.MemoryCandidateMapper;
import com.researchos.memory.model.MemoryCandidate;
import com.researchos.memory.model.UserMemory;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 候选记忆用例测试：确认前可改内容、归属隔离（40300/40400）、已处理或过期 40900、拒绝写反馈。
 */
class MemoryCandidateServiceTest {

    private final MemoryCandidateMapper candidateMapper = mock(MemoryCandidateMapper.class);
    private final PersonalMemoryService personalMemoryService = mock(PersonalMemoryService.class);
    private final AuditService auditService = mock(AuditService.class);
    private final MemoryCandidateService service = new MemoryCandidateService(candidateMapper,
            personalMemoryService, auditService);

    private final MemoryCandidate pending = new MemoryCandidate();
    private final UserMemory acceptedMemory = new UserMemory();

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "unit-test");
        assistant.setCurrentNamespace("unit-test");
        TableInfoHelper.initTableInfo(assistant, MemoryCandidate.class);
    }

    @BeforeEach
    void setUp() {
        pending.setId(20L);
        pending.setUserId(1L);
        pending.setMemoryType("ANSWER_PREFERENCE");
        pending.setScope("GLOBAL");
        pending.setContent("回答都先给结论");
        pending.setStatus("PENDING");
        pending.setSourceType("CHAT");
        pending.setExpiresAt(LocalDateTime.now().plusDays(30));
        pending.setDeleted(0L);

        acceptedMemory.setId(30L);
        acceptedMemory.setUserId(1L);
        acceptedMemory.setMemoryType("ANSWER_PREFERENCE");
        acceptedMemory.setScope("GLOBAL");
        acceptedMemory.setContent("回答先给结论");
        acceptedMemory.setStatus("ACTIVE");
        acceptedMemory.setSourceType("CANDIDATE");
        acceptedMemory.setSourceId(20L);
        acceptedMemory.setPriority(50);
        acceptedMemory.setUseCount(0);
        acceptedMemory.setDeleted(0L);

        when(candidateMapper.selectById(20L)).thenReturn(pending);
        when(personalMemoryService.insertMemory(eq(1L), eq("USER"), any(), any(), any(), any(), any(),
                any(), eq("CANDIDATE"), eq(20L))).thenReturn(acceptedMemory);
    }

    @Test
    void acceptShouldCreateMemoryAndMarkCandidateAccepted() {
        var response = service.accept(20L, 1L, "USER", new MemoryAcceptRequest(null, null, null, null,
                "  回答先给结论  ", null));

        assertThat(response.id()).isEqualTo(30L);
        assertThat(response.sourceType()).isEqualTo("CANDIDATE");
        verify(personalMemoryService).insertMemory(eq(1L), eq("USER"), eq("ANSWER_PREFERENCE"),
                eq("GLOBAL"), isNull(), isNull(), eq("  回答先给结论  "), isNull(), eq("CANDIDATE"), eq(20L));
        verify(candidateMapper).update(eq(null), any());
        verify(personalMemoryService).recordFeedback(1L, 30L, 20L, "CONFIRM",
                "回答都先给结论", "回答先给结论", null);
    }

    @Test
    void acceptWithoutBodyShouldUseCandidateContent() {
        when(personalMemoryService.insertMemory(eq(1L), eq("USER"), eq("ANSWER_PREFERENCE"), eq("GLOBAL"),
                isNull(), isNull(), eq("回答都先给结论"), isNull(), eq("CANDIDATE"), eq(20L)))
                .thenReturn(acceptedMemory);

        service.accept(20L, 1L, "USER", null);

        verify(personalMemoryService).insertMemory(eq(1L), eq("USER"), eq("ANSWER_PREFERENCE"),
                eq("GLOBAL"), isNull(), isNull(), eq("回答都先给结论"), isNull(), eq("CANDIDATE"), eq(20L));
    }

    @Test
    void otherUsersCandidateShouldBeForbidden() {
        assertCode(() -> service.accept(20L, 2L, "USER", null), ResultCode.FORBIDDEN);
        assertCode(() -> service.reject(20L, 2L, null), ResultCode.FORBIDDEN);
        verify(personalMemoryService, never()).insertMemory(any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any());
    }

    @Test
    void missingCandidateShouldBeNotFound() {
        when(candidateMapper.selectById(99L)).thenReturn(null);
        assertCode(() -> service.accept(99L, 1L, "USER", null), ResultCode.NOT_FOUND);
    }

    @Test
    void processedCandidateShouldConflict() {
        pending.setStatus("ACCEPTED");
        assertCode(() -> service.accept(20L, 1L, "USER", null), ResultCode.STATE_CONFLICT);
        assertCode(() -> service.reject(20L, 1L, null), ResultCode.STATE_CONFLICT);
    }

    @Test
    void expiredCandidateShouldBeMarkedExpiredAndConflict() {
        pending.setExpiresAt(LocalDateTime.now().minusDays(1));
        assertCode(() -> service.accept(20L, 1L, "USER", null), ResultCode.STATE_CONFLICT);
        verify(candidateMapper).update(eq(null), any());
        verify(personalMemoryService, never()).insertMemory(any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any());
    }

    @Test
    void rejectShouldMarkRejectedAndRecordFeedback() {
        MemoryCandidate rejected = new MemoryCandidate();
        rejected.setId(20L);
        rejected.setUserId(1L);
        rejected.setMemoryType("ANSWER_PREFERENCE");
        rejected.setScope("GLOBAL");
        rejected.setContent("回答都先给结论");
        rejected.setStatus("REJECTED");
        rejected.setSourceType("CHAT");
        rejected.setDeleted(0L);
        when(candidateMapper.selectById(20L)).thenReturn(pending, rejected);

        var response = service.reject(20L, 1L, new MemoryRejectRequest("不需要"));

        assertThat(response.status()).isEqualTo("REJECTED");
        verify(candidateMapper).update(eq(null), any());
        ArgumentCaptor<String> actionCaptor = ArgumentCaptor.forClass(String.class);
        verify(personalMemoryService).recordFeedback(eq(1L), isNull(), eq(20L), actionCaptor.capture(),
                eq("回答都先给结论"), isNull(), eq("不需要"));
        assertThat(actionCaptor.getValue()).isEqualTo("REJECT");
    }

    private void assertCode(Runnable action, ResultCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getResultCode())
                .isEqualTo(expected);
    }
}
