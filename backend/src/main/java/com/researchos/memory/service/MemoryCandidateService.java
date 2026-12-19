package com.researchos.memory.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.memory.dto.MemoryAcceptRequest;
import com.researchos.memory.dto.MemoryCandidateResponse;
import com.researchos.memory.dto.MemoryRejectRequest;
import com.researchos.memory.dto.MemoryResponse;
import com.researchos.memory.mapper.MemoryCandidateMapper;
import com.researchos.memory.model.MemoryCandidate;
import com.researchos.memory.model.UserMemory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 候选记忆用例：待确认列表（含 30 天过期置 EXPIRED）、确认（可先改内容）与拒绝。
 * 候选必须经用户确认才写入正式记忆，不自动生效；非本人候选 40300，不存在 40400，已处理或过期 40900。
 */
@Service
public class MemoryCandidateService {

    private static final String AUDIT_TARGET = "MEMORY_CANDIDATE";
    private static final int MAX_NOTE_LENGTH = 500;

    private final MemoryCandidateMapper candidateMapper;
    private final PersonalMemoryService personalMemoryService;
    private final AuditService auditService;

    public MemoryCandidateService(MemoryCandidateMapper candidateMapper,
                                  PersonalMemoryService personalMemoryService,
                                  AuditService auditService) {
        this.candidateMapper = candidateMapper;
        this.personalMemoryService = personalMemoryService;
        this.auditService = auditService;
    }

    public List<MemoryCandidateResponse> listPending(Long userId) {
        expireOverdue(userId);
        return candidateMapper.selectList(new LambdaQueryWrapper<MemoryCandidate>()
                        .eq(MemoryCandidate::getUserId, userId)
                        .eq(MemoryCandidate::getDeleted, 0L)
                        .eq(MemoryCandidate::getStatus, "PENDING")
                        .orderByDesc(MemoryCandidate::getId))
                .stream().map(MemoryCandidateService::toResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public MemoryResponse accept(Long candidateId, Long userId, String roleCode,
                                 MemoryAcceptRequest request) {
        MemoryCandidate candidate = requirePendingOwned(candidateId, userId);

        String memoryType = request != null && request.memoryType() != null
                ? request.memoryType() : candidate.getMemoryType();
        String scope = request != null && request.scope() != null
                ? request.scope() : candidate.getScope();
        Long rawProjectId = request != null && request.projectId() != null
                ? request.projectId()
                : ("PROJECT".equals(scope) ? candidate.getProjectId() : null);
        String rawTaskType = request != null && request.taskType() != null
                ? request.taskType()
                : ("TASK_TYPE".equals(scope) ? candidate.getTaskType() : null);
        String content = request != null && request.content() != null
                ? request.content() : candidate.getContent();
        Integer priority = request == null ? null : request.priority();

        // 先校验并落正式记忆；校验失败时抛错，候选保持 PENDING
        UserMemory memory = personalMemoryService.insertMemory(userId, roleCode, memoryType, scope,
                rawProjectId, rawTaskType, content, priority, "CANDIDATE", candidate.getId());

        candidateMapper.update(null, new LambdaUpdateWrapper<MemoryCandidate>()
                .eq(MemoryCandidate::getId, candidate.getId())
                .eq(MemoryCandidate::getStatus, "PENDING")
                .set(MemoryCandidate::getStatus, "ACCEPTED")
                .setSql("version = version + 1"));
        personalMemoryService.recordFeedback(userId, memory.getId(), candidate.getId(), "CONFIRM",
                candidate.getContent(), memory.getContent(), null);
        auditService.record(userId, "MEMORY_CANDIDATE_ACCEPT", AUDIT_TARGET, candidate.getId(),
                Map.of("memoryId", memory.getId(), "memoryType", memory.getMemoryType(),
                        "scope", memory.getScope()));
        return PersonalMemoryService.toResponse(memory);
    }

    @Transactional(rollbackFor = Exception.class)
    public MemoryCandidateResponse reject(Long candidateId, Long userId, MemoryRejectRequest request) {
        MemoryCandidate candidate = requirePendingOwned(candidateId, userId);
        String note = request == null ? null : trimToNull(request.note());
        if (note != null && note.length() > MAX_NOTE_LENGTH) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "备注不能超过 " + MAX_NOTE_LENGTH + " 字");
        }
        candidateMapper.update(null, new LambdaUpdateWrapper<MemoryCandidate>()
                .eq(MemoryCandidate::getId, candidate.getId())
                .eq(MemoryCandidate::getStatus, "PENDING")
                .set(MemoryCandidate::getStatus, "REJECTED")
                .setSql("version = version + 1"));
        personalMemoryService.recordFeedback(userId, null, candidate.getId(), "REJECT",
                candidate.getContent(), null, note);
        auditService.record(userId, "MEMORY_CANDIDATE_REJECT", AUDIT_TARGET, candidate.getId(),
                Map.of("memoryType", candidate.getMemoryType()));
        return toResponse(candidateMapper.selectById(candidate.getId()));
    }

    /** 归属与状态校验：不存在 40400，非本人 40300，非 PENDING 或已过期 40900 */
    private MemoryCandidate requirePendingOwned(Long candidateId, Long userId) {
        MemoryCandidate candidate = candidateMapper.selectById(candidateId);
        if (candidate == null || (candidate.getDeleted() != null && candidate.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "候选记忆不存在或已删除");
        }
        if (!candidate.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能操作本人的候选记忆");
        }
        if (!"PENDING".equals(candidate.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "候选记忆已过期或已处理");
        }
        if (candidate.getExpiresAt() != null && candidate.getExpiresAt().isBefore(LocalDateTime.now())) {
            candidateMapper.update(null, new LambdaUpdateWrapper<MemoryCandidate>()
                    .eq(MemoryCandidate::getId, candidate.getId())
                    .eq(MemoryCandidate::getStatus, "PENDING")
                    .set(MemoryCandidate::getStatus, "EXPIRED")
                    .setSql("version = version + 1"));
            throw new BusinessException(ResultCode.STATE_CONFLICT, "候选记忆已过期，请重新触发提炼");
        }
        return candidate;
    }

    /** 过期候选惰性置 EXPIRED：默认 30 天有效期，不依赖定时任务 */
    private void expireOverdue(Long userId) {
        candidateMapper.update(null, new LambdaUpdateWrapper<MemoryCandidate>()
                .eq(MemoryCandidate::getUserId, userId)
                .eq(MemoryCandidate::getDeleted, 0L)
                .eq(MemoryCandidate::getStatus, "PENDING")
                .isNotNull(MemoryCandidate::getExpiresAt)
                .lt(MemoryCandidate::getExpiresAt, LocalDateTime.now())
                .set(MemoryCandidate::getStatus, "EXPIRED")
                .setSql("version = version + 1"));
    }

    private static MemoryCandidateResponse toResponse(MemoryCandidate entity) {
        return new MemoryCandidateResponse(entity.getId(), entity.getProjectId(),
                entity.getMemoryType(), entity.getScope(), entity.getTaskType(), entity.getContent(),
                entity.getEvidenceText(), entity.getSourceType(), entity.getSourceId(),
                entity.getSourceRef(), entity.getConfidence(), entity.getStatus(),
                entity.getExpiresAt(), entity.getCreatedAt());
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
