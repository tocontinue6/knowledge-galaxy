package com.researchos.settings;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.conversation.Conversation;
import com.researchos.conversation.mapper.ConversationMapper;
import com.researchos.dashboard.mapper.DashboardMapper;
import com.researchos.model.ModelProperties;
import com.researchos.settings.dto.ChangePasswordRequest;
import com.researchos.settings.dto.ExportSummaryResponse;
import com.researchos.settings.dto.ModelSettingsResponse;
import com.researchos.settings.dto.SetLoginEmailRequest;
import com.researchos.settings.dto.SettingsProfileResponse;
import com.researchos.settings.dto.StartupPreferenceResponse;
import com.researchos.settings.dto.TaskCleanupResponse;
import com.researchos.settings.dto.UpdateProfileRequest;
import com.researchos.settings.dto.UpdateStartupPreferenceRequest;
import com.researchos.settings.mapper.UserStartupPreferenceMapper;
import com.researchos.task.TaskRecord;
import com.researchos.task.mapper.TaskMapper;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 设置用例：账户资料、改密、模型配置只读、数据导出占位、任务清理。
 * 所有操作仅作用于当前登录用户，不提供跨用户修改入口。
 */
@Service
public class SettingsService {

    private static final int DEFAULT_RETENTION_DAYS = 30;
    private static final int MAX_RETENTION_DAYS = 365;
    private static final String DEFAULT_STARTUP_MODE = "AUTO_FAST";
    private static final Set<String> STARTUP_MODES = Set.of("AUTO_FAST", "SHOW_INTRO", "ASK_EACH_TIME");

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final ModelProperties modelProperties;
    private final DashboardMapper dashboardMapper;
    private final ConversationMapper conversationMapper;
    private final TaskMapper taskMapper;
    private final AuditService auditService;
    private final UserStartupPreferenceMapper startupPreferenceMapper;

    public SettingsService(SysUserMapper userMapper, PasswordEncoder passwordEncoder,
                           ModelProperties modelProperties, DashboardMapper dashboardMapper,
                           ConversationMapper conversationMapper, TaskMapper taskMapper,
                           AuditService auditService,
                           UserStartupPreferenceMapper startupPreferenceMapper) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.modelProperties = modelProperties;
        this.dashboardMapper = dashboardMapper;
        this.conversationMapper = conversationMapper;
        this.taskMapper = taskMapper;
        this.auditService = auditService;
        this.startupPreferenceMapper = startupPreferenceMapper;
    }

    public SettingsProfileResponse profile(Long userId) {
        SysUser user = requireUser(userId);
        return toProfile(user);
    }

    public SettingsProfileResponse updateProfile(Long userId, UpdateProfileRequest request) {
        requireUser(userId);
        SysUser patch = new SysUser();
        patch.setId(userId);
        patch.setDisplayName(request.displayName().trim());
        patch.setResearchField(request.researchField());
        patch.setResearchInterests(request.researchInterests());
        patch.setBio(request.bio());
        if (request.profilePublic() != null) {
            patch.setProfilePublic(request.profilePublic() ? 1 : 0);
        }
        patch.setUpdatedBy(userId);
        userMapper.updateById(patch);
        auditService.record(userId, "PROFILE_UPDATE", "USER", userId,
                Map.of("displayName", request.displayName().trim()));
        return profile(userId);
    }

    public void changePassword(Long userId, ChangePasswordRequest request) {
        SysUser user = requireUser(userId);
        String currentHash = user.getPasswordHash();
        boolean hasPassword = currentHash != null && !currentHash.isBlank();
        if (hasPassword) {
            if (request.oldPassword() == null
                    || !passwordEncoder.matches(request.oldPassword(), currentHash)) {
                throw new BusinessException(ResultCode.AUTH_INVALID_CREDENTIALS, "原密码错误");
            }
            if (request.oldPassword().equals(request.newPassword())) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "新密码不能与原密码相同");
            }
        }
        SysUser patch = new SysUser();
        patch.setId(userId);
        patch.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        patch.setUpdatedBy(userId);
        userMapper.updateById(patch);
        auditService.record(userId, "PASSWORD_CHANGE", "USER", userId,
                Map.of("result", "success", "firstSet", !hasPassword));
    }

    /**
     * 补设登录邮箱：仅当前无邮箱的账号（Zotero 首次登录自动创建）可设置一次，
     * 便于用户后续用邮箱+密码登录并满足解绑 Zotero 登录的保护条件。
     */
    public void setLoginEmail(Long userId, SetLoginEmailRequest request) {
        SysUser user = requireUser(userId);
        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "当前账号已设置登录邮箱，不支持直接修改");
        }
        String email = request.email().trim().toLowerCase();
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEmail, email)
                .ne(SysUser::getId, userId)
                .eq(SysUser::getDeleted, 0L));
        if (exists != null && exists > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该邮箱已被其他账号使用");
        }
        SysUser patch = new SysUser();
        patch.setId(userId);
        patch.setEmail(email);
        patch.setUpdatedBy(userId);
        userMapper.updateById(patch);
        auditService.record(userId, "LOGIN_EMAIL_SET", "USER", userId, Map.of("email", email));
    }

    public StartupPreferenceResponse startupPreference(Long userId) {
        requireUser(userId);
        return toStartupPreference(findStartupPreference(userId));
    }

    /**
     * 更新当前用户的启动偏好；字段为空表示保持原值，首次写入时按默认值补齐。
     */
    public StartupPreferenceResponse updateStartupPreference(Long userId, UpdateStartupPreferenceRequest request) {
        requireUser(userId);
        String mode = request.startupMode();
        if (mode != null && !STARTUP_MODES.contains(mode)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "启动模式不合法");
        }
        UserStartupPreference existing = findStartupPreference(userId);
        if (existing == null) {
            UserStartupPreference created = new UserStartupPreference();
            created.setUserId(userId);
            created.setStartupMode(mode != null ? mode : DEFAULT_STARTUP_MODE);
            created.setOnboardingCompleted(Boolean.TRUE.equals(request.onboardingCompleted()) ? 1 : 0);
            created.setLastIntroVersion(request.lastIntroVersion());
            created.setReduceMotion(Boolean.TRUE.equals(request.reduceMotion()) ? 1 : 0);
            created.setCreatedBy(userId);
            created.setUpdatedBy(userId);
            created.setDeleted(0L);
            startupPreferenceMapper.insert(created);
            return toStartupPreference(created);
        }
        UserStartupPreference patch = new UserStartupPreference();
        patch.setId(existing.getId());
        if (mode != null) {
            patch.setStartupMode(mode);
        }
        if (request.onboardingCompleted() != null) {
            patch.setOnboardingCompleted(request.onboardingCompleted() ? 1 : 0);
        }
        if (request.lastIntroVersion() != null) {
            patch.setLastIntroVersion(request.lastIntroVersion());
        }
        if (request.reduceMotion() != null) {
            patch.setReduceMotion(request.reduceMotion() ? 1 : 0);
        }
        patch.setUpdatedBy(userId);
        startupPreferenceMapper.updateById(patch);
        return toStartupPreference(findStartupPreference(userId));
    }

    public ModelSettingsResponse model() {
        boolean bailian = "bailian".equalsIgnoreCase(modelProperties.getProvider());
        boolean hasKey = modelProperties.getApiKey() != null && !modelProperties.getApiKey().isBlank();
        boolean configured = bailian && hasKey;
        String note = configured
                ? "已配置百炼模型，回答与向量均调用真实接口"
                : "当前为离线 Mock 模式：无 Key 或未切到 bailian，回答与向量均为本地模拟";
        return new ModelSettingsResponse(modelProperties.getProvider(), modelProperties.getChatModel(),
                modelProperties.getEmbeddingModel(), modelProperties.getEmbeddingDim(), configured,
                !configured, note);
    }

    public ExportSummaryResponse exportSummary(Long userId) {
        long conversations = conversationMapper.selectCount(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getUserId, userId)
                .eq(Conversation::getDeleted, 0L));
        return new ExportSummaryResponse(LocalDateTime.now(),
                dashboardMapper.countProjects(userId),
                dashboardMapper.countPapers(userId),
                dashboardMapper.countKnowledge(userId),
                conversations,
                "MVP 数据导出为占位能力：可导出项目、文献与知识条目，后续版本提供压缩包下载");
    }

    /**
     * 清理当前用户终态任务（COMPLETED / FAILED / CANCELLED），只做软删除。
     */
    public TaskCleanupResponse cleanupTasks(Long userId, Integer retentionDays) {
        int days = retentionDays == null ? DEFAULT_RETENTION_DAYS : retentionDays;
        days = Math.max(1, Math.min(days, MAX_RETENTION_DAYS));
        LocalDateTime before = LocalDateTime.now().minusDays(days);
        int removed = taskMapper.update(null, new LambdaUpdateWrapper<TaskRecord>()
                .eq(TaskRecord::getUserId, userId)
                .eq(TaskRecord::getDeleted, 0L)
                .in(TaskRecord::getStatus, List.of("COMPLETED", "FAILED", "CANCELLED"))
                .lt(TaskRecord::getCreatedAt, before)
                .setSql("deleted = id"));
        auditService.record(userId, "TASK_CLEANUP", "TASK", null,
                Map.of("removed", removed, "retentionDays", days));
        return new TaskCleanupResponse(removed, days);
    }

    private UserStartupPreference findStartupPreference(Long userId) {
        List<UserStartupPreference> rows = startupPreferenceMapper.selectList(
                new LambdaQueryWrapper<UserStartupPreference>()
                        .eq(UserStartupPreference::getUserId, userId)
                        .eq(UserStartupPreference::getDeleted, 0L)
                        .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private StartupPreferenceResponse toStartupPreference(UserStartupPreference preference) {
        if (preference == null) {
            return new StartupPreferenceResponse(DEFAULT_STARTUP_MODE, false, null, false);
        }
        String mode = preference.getStartupMode();
        if (mode == null || !STARTUP_MODES.contains(mode)) {
            mode = DEFAULT_STARTUP_MODE;
        }
        return new StartupPreferenceResponse(mode,
                preference.getOnboardingCompleted() != null && preference.getOnboardingCompleted() == 1,
                preference.getLastIntroVersion(),
                preference.getReduceMotion() != null && preference.getReduceMotion() == 1);
    }

    private SysUser requireUser(Long userId) {
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .eq(SysUser::getDeleted, 0L)
                .last("LIMIT 1"));
        if (users.isEmpty()) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "账号不存在或已注销");
        }
        return users.get(0);
    }

    private SettingsProfileResponse toProfile(SysUser user) {
        boolean mentorVerified = user.getMentorVerified() != null && user.getMentorVerified() == 1;
        boolean profilePublic = user.getProfilePublic() != null && user.getProfilePublic() == 1;
        return new SettingsProfileResponse(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getRoleCode(), user.getStatus(), mentorVerified, user.getResearchField(),
                user.getResearchInterests(), user.getBio(), profilePublic,
                user.getLastLoginAt(), user.getCreatedAt());
    }
}
