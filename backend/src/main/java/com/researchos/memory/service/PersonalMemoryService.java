package com.researchos.memory.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.memory.dto.MemoryCreateRequest;
import com.researchos.memory.dto.MemoryFeedbackResponse;
import com.researchos.memory.dto.MemoryResponse;
import com.researchos.memory.dto.MemoryUpdateRequest;
import com.researchos.memory.mapper.MemoryFeedbackMapper;
import com.researchos.memory.mapper.UserMemoryMapper;
import com.researchos.memory.model.MemoryFeedback;
import com.researchos.memory.model.UserMemory;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 个人记忆用例：手动新增、编辑、启停、软删、变更历史。
 * 严格按 user_id 隔离：非本人记忆一律 40300，不存在或已删除一律 40400；
 * 所有变更动作追加写入 biz_memory_feedback，供来源追溯。
 */
@Service
public class PersonalMemoryService {

    static final Set<String> MEMORY_TYPES = Set.of(
            "ANSWER_PREFERENCE", "RESEARCH_PREFERENCE", "BEHAVIOR_RULE", "PROJECT_CONTEXT");
    static final Set<String> SCOPES = Set.of("GLOBAL", "PROJECT", "TASK_TYPE");
    static final Set<String> TASK_TYPES = Set.of(
            "QA", "SUMMARIZE", "TRANSLATE", "SELECTION_ASK", "COLLECT_LINKS",
            "LITERATURE_ANALYSIS", "COMPARE", "KNOWLEDGE_WRITE", "TASK_STATUS");
    static final int MAX_CONTENT_LENGTH = 1000;
    static final int DEFAULT_PRIORITY = 50;
    private static final String AUDIT_TARGET = "USER_MEMORY";

    private final UserMemoryMapper memoryMapper;
    private final MemoryFeedbackMapper feedbackMapper;
    private final ProjectAccessGuard projectAccessGuard;
    private final AuditService auditService;

    public PersonalMemoryService(UserMemoryMapper memoryMapper, MemoryFeedbackMapper feedbackMapper,
                                 ProjectAccessGuard projectAccessGuard, AuditService auditService) {
        this.memoryMapper = memoryMapper;
        this.feedbackMapper = feedbackMapper;
        this.projectAccessGuard = projectAccessGuard;
        this.auditService = auditService;
    }

    public List<MemoryResponse> list(Long userId, String memoryType, String scope, Long projectId) {
        String typeFilter = memoryType == null || memoryType.isBlank() ? null : requireMemoryType(memoryType);
        String scopeFilter = scope == null || scope.isBlank() ? null : normalizeScope(scope);
        return memoryMapper.selectList(new LambdaQueryWrapper<UserMemory>()
                        .eq(UserMemory::getUserId, userId)
                        .eq(UserMemory::getDeleted, 0L)
                        .eq(typeFilter != null, UserMemory::getMemoryType, typeFilter)
                        .eq(scopeFilter != null, UserMemory::getScope, scopeFilter)
                        .eq(projectId != null, UserMemory::getProjectId, projectId)
                        .orderByDesc(UserMemory::getId))
                .stream().map(PersonalMemoryService::toResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public MemoryResponse create(Long userId, String roleCode, MemoryCreateRequest request) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请求体不能为空");
        }
        UserMemory saved = insertMemory(userId, roleCode, request.memoryType(), request.scope(),
                request.projectId(), request.taskType(), request.content(), request.priority(),
                "MANUAL", null);
        recordFeedback(userId, saved.getId(), null, "CONFIRM", null, saved.getContent(), null);
        auditService.record(userId, "MEMORY_CREATE", AUDIT_TARGET, saved.getId(),
                Map.of("memoryType", saved.getMemoryType(), "scope", saved.getScope()));
        return toResponse(saved);
    }

    @Transactional(rollbackFor = Exception.class)
    public MemoryResponse update(Long id, Long userId, String roleCode, MemoryUpdateRequest request) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请求体不能为空");
        }
        UserMemory entity = requireOwned(id, userId);
        String memoryType = requireMemoryType(
                request.memoryType() != null ? request.memoryType() : entity.getMemoryType());
        String scopeRaw = request.scope() != null ? request.scope() : entity.getScope();
        Long rawProjectId = request.projectId() != null ? request.projectId()
                : ("PROJECT".equals(scopeRaw) ? entity.getProjectId() : null);
        String rawTaskType = request.taskType() != null ? request.taskType()
                : ("TASK_TYPE".equals(scopeRaw) ? entity.getTaskType() : null);
        ScopeSpec spec = resolveScope(scopeRaw, rawProjectId, rawTaskType, userId, roleCode);
        String content = requireContent(request.content() != null ? request.content() : entity.getContent());
        int priority = normalizePriority(request.priority() != null ? request.priority() : entity.getPriority());

        memoryMapper.update(null, new LambdaUpdateWrapper<UserMemory>()
                .eq(UserMemory::getId, id)
                .eq(UserMemory::getDeleted, 0L)
                .set(UserMemory::getMemoryType, memoryType)
                .set(UserMemory::getScope, spec.scope())
                .set(UserMemory::getProjectId, spec.projectId())
                .set(UserMemory::getTaskType, spec.taskType())
                .set(UserMemory::getContent, content)
                .set(UserMemory::getPriority, priority)
                .set(UserMemory::getUpdatedBy, userId)
                .setSql("version = version + 1"));
        recordFeedback(userId, id, null, "EDIT", entity.getContent(), content, null);
        auditService.record(userId, "MEMORY_UPDATE", AUDIT_TARGET, id,
                Map.of("memoryType", memoryType, "scope", spec.scope()));
        return toResponse(memoryMapper.selectById(id));
    }

    @Transactional(rollbackFor = Exception.class)
    public MemoryResponse disable(Long id, Long userId) {
        return changeStatus(id, userId, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public MemoryResponse enable(Long id, Long userId) {
        return changeStatus(id, userId, true);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Long userId) {
        UserMemory entity = requireOwned(id, userId);
        memoryMapper.update(null, new LambdaUpdateWrapper<UserMemory>()
                .eq(UserMemory::getId, id)
                .eq(UserMemory::getDeleted, 0L)
                .set(UserMemory::getDeleted, id)
                .set(UserMemory::getUpdatedBy, userId)
                .setSql("version = version + 1"));
        recordFeedback(userId, id, null, "DELETE", entity.getContent(), null, null);
        auditService.record(userId, "MEMORY_DELETE", AUDIT_TARGET, id,
                Map.of("memoryType", entity.getMemoryType()));
    }

    public List<MemoryFeedbackResponse> feedbacks(Long id, Long userId) {
        requireOwned(id, userId);
        return feedbackMapper.selectList(new LambdaQueryWrapper<MemoryFeedback>()
                        .eq(MemoryFeedback::getMemoryId, id)
                        .eq(MemoryFeedback::getUserId, userId)
                        .orderByDesc(MemoryFeedback::getId))
                .stream()
                .map(row -> new MemoryFeedbackResponse(row.getId(), row.getMemoryId(),
                        row.getCandidateId(), row.getAction(), row.getBeforeContent(),
                        row.getAfterContent(), row.getNote(), row.getCreatedAt()))
                .toList();
    }

    /**
     * 校验并写入一条正式记忆（供手动新增与候选确认共用），不写反馈记录。
     */
    UserMemory insertMemory(Long userId, String roleCode, String memoryTypeRaw, String scopeRaw,
                            Long projectIdRaw, String taskTypeRaw, String contentRaw, Integer priorityRaw,
                            String sourceType, Long sourceId) {
        String memoryType = requireMemoryType(memoryTypeRaw);
        ScopeSpec spec = resolveScope(scopeRaw, projectIdRaw, taskTypeRaw, userId, roleCode);
        String content = requireContent(contentRaw);
        int priority = normalizePriority(priorityRaw);

        UserMemory row = new UserMemory();
        row.setUserId(userId);
        row.setProjectId(spec.projectId());
        row.setMemoryType(memoryType);
        row.setScope(spec.scope());
        row.setTaskType(spec.taskType());
        row.setContent(content);
        row.setStatus("ACTIVE");
        row.setSourceType(sourceType);
        row.setSourceId(sourceId);
        row.setPriority(priority);
        row.setUseCount(0);
        row.setCreatedBy(userId);
        row.setUpdatedBy(userId);
        row.setVersion(0);
        row.setDeleted(0L);
        memoryMapper.insert(row);
        return memoryMapper.selectById(row.getId());
    }

    /** 记忆反馈只追加：确认、编辑、拒绝、停用、启用、删除与使用都走这里 */
    void recordFeedback(Long userId, Long memoryId, Long candidateId, String action,
                        String beforeContent, String afterContent, String note) {
        MemoryFeedback row = new MemoryFeedback();
        row.setUserId(userId);
        row.setMemoryId(memoryId);
        row.setCandidateId(candidateId);
        row.setAction(action);
        row.setBeforeContent(beforeContent);
        row.setAfterContent(afterContent);
        row.setNote(note);
        feedbackMapper.insert(row);
    }

    /** 归属校验：先判存在与软删，再判是否本人，避免越权探测他人记忆 */
    UserMemory requireOwned(Long id, Long userId) {
        UserMemory entity = memoryMapper.selectById(id);
        if (entity == null || (entity.getDeleted() != null && entity.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "记忆不存在或已删除");
        }
        if (!entity.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能操作本人的记忆");
        }
        return entity;
    }

    private MemoryResponse changeStatus(Long id, Long userId, boolean enable) {
        UserMemory entity = requireOwned(id, userId);
        String target = enable ? "ACTIVE" : "DISABLED";
        if (target.equals(entity.getStatus())) {
            return toResponse(entity);
        }
        memoryMapper.update(null, new LambdaUpdateWrapper<UserMemory>()
                .eq(UserMemory::getId, id)
                .eq(UserMemory::getDeleted, 0L)
                .set(UserMemory::getStatus, target)
                .set(UserMemory::getUpdatedBy, userId)
                .setSql("version = version + 1"));
        String action = enable ? "ENABLE" : "DISABLE";
        recordFeedback(userId, id, null, action, entity.getContent(), entity.getContent(), null);
        auditService.record(userId, "MEMORY_" + action, AUDIT_TARGET, id,
                Map.of("memoryType", entity.getMemoryType()));
        return toResponse(memoryMapper.selectById(id));
    }

    /** 作用范围解析：PROJECT 必须绑定可访问项目，TASK_TYPE 必须指定合法任务类型，GLOBAL 清空附加字段 */
    ScopeSpec resolveScope(String scopeRaw, Long projectIdRaw, String taskTypeRaw,
                           Long userId, String roleCode) {
        String scope = normalizeScope(scopeRaw);
        if ("PROJECT".equals(scope)) {
            if (projectIdRaw == null) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "项目记忆必须指定项目");
            }
            projectAccessGuard.require(projectIdRaw, userId, roleCode);
            return new ScopeSpec("PROJECT", projectIdRaw, null);
        }
        if ("TASK_TYPE".equals(scope)) {
            return new ScopeSpec("TASK_TYPE", null, requireTaskType(taskTypeRaw));
        }
        return new ScopeSpec("GLOBAL", null, null);
    }

    static String requireMemoryType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "记忆类型不能为空");
        }
        String type = raw.trim().toUpperCase();
        if (!MEMORY_TYPES.contains(type)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的记忆类型：" + raw);
        }
        return type;
    }

    static String normalizeScope(String raw) {
        if (raw == null || raw.isBlank()) {
            return "GLOBAL";
        }
        String scope = raw.trim().toUpperCase();
        if (!SCOPES.contains(scope)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的作用范围：" + raw);
        }
        return scope;
    }

    static String requireTaskType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "任务类型记忆必须指定任务类型");
        }
        String taskType = raw.trim().toUpperCase();
        if (!TASK_TYPES.contains(taskType)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的任务类型：" + raw);
        }
        return taskType;
    }

    static String requireContent(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "记忆内容不能为空");
        }
        String content = raw.trim();
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "记忆内容不能超过 " + MAX_CONTENT_LENGTH + " 字");
        }
        return content;
    }

    static int normalizePriority(Integer raw) {
        if (raw == null) {
            return DEFAULT_PRIORITY;
        }
        if (raw < 0 || raw > 100) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "优先级范围 0-100");
        }
        return raw;
    }

    static MemoryResponse toResponse(UserMemory entity) {
        return new MemoryResponse(entity.getId(), entity.getMemoryType(), entity.getScope(),
                entity.getProjectId(), entity.getTaskType(), entity.getContent(), entity.getStatus(),
                entity.getSourceType(), entity.getSourceId(), entity.getPriority(), entity.getUseCount(),
                entity.getLastUsedAt(), entity.getCreatedAt(), entity.getUpdatedAt());
    }

    /** 解析后的作用范围：scope 与 projectId / taskType 的合法组合 */
    record ScopeSpec(String scope, Long projectId, String taskType) {
    }
}
