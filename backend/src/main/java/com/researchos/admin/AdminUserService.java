package com.researchos.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.admin.dto.AdminUserBatchResult;
import com.researchos.admin.dto.AdminUserItem;
import com.researchos.admin.dto.AdminUserQuery;
import com.researchos.admin.dto.AdminUserStats;
import com.researchos.admin.dto.ResetPasswordResponse;
import com.researchos.audit.AuditService;
import com.researchos.auth.TokenRevocationService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 管理端用户管理用例：分页查询、统计、启用/禁用、导师认证标记、重置密码。
 * 用户表软删除采用 deleted = id 的约定，所有查询显式带 deleted = 0；任何输出都不含 password_hash。
 */
@Service
public class AdminUserService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int TEMPORARY_PASSWORD_LENGTH = 12;
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_DISABLED = "DISABLED";
    private static final String ROLE_ADMIN = "ADMIN";
    private static final String ROLE_USER = "USER";
    private static final Set<String> ROLES = Set.of(ROLE_ADMIN, ROLE_USER);
    private static final int MAX_BATCH_SIZE = 100;
    /** 去掉易混淆字符（I/O/l/0/1），便于管理员口述临时密码 */
    private static final String PASSWORD_ALPHABET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final TokenRevocationService revocationService;

    public AdminUserService(SysUserMapper userMapper, PasswordEncoder passwordEncoder,
                            AuditService auditService, TokenRevocationService revocationService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.revocationService = revocationService;
    }

    public PageResult<AdminUserItem> list(AdminUserQuery query) {
        int safePageNum = query.pageNum() == null ? 1 : Math.max(query.pageNum(), 1);
        int safePageSize = query.pageSize() == null
                ? 20 : Math.min(Math.max(query.pageSize(), 1), MAX_PAGE_SIZE);
        String keyword = trimToNull(query.keyword());
        String status = trimToNull(query.status());
        String role = trimToNull(query.role());

        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getDeleted, 0L)
                .eq(status != null, SysUser::getStatus, status)
                .eq(role != null, SysUser::getRoleCode, role)
                .eq(query.mentorVerified() != null, SysUser::getMentorVerified,
                        Boolean.TRUE.equals(query.mentorVerified()) ? 1 : 0)
                .orderByDesc(SysUser::getId);
        if (keyword != null) {
            wrapper.and(w -> w.like(SysUser::getDisplayName, keyword)
                    .or().like(SysUser::getEmail, keyword));
        }

        Page<SysUser> page = userMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        return new PageResult<>(page.getRecords().stream().map(this::toItem).toList(),
                page.getTotal(), safePageNum, safePageSize);
    }

    public AdminUserStats stats() {
        long total = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getDeleted, 0L));
        long active = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getDeleted, 0L)
                .eq(SysUser::getStatus, STATUS_ACTIVE));
        long disabled = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getDeleted, 0L)
                .eq(SysUser::getStatus, STATUS_DISABLED));
        long mentors = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getDeleted, 0L)
                .eq(SysUser::getMentorVerified, 1));
        return new AdminUserStats(total, active, disabled, mentors);
    }

    @Transactional(rollbackFor = Exception.class)
    public AdminUserItem updateStatus(Long actorId, Long userId, String status) {
        if (!STATUS_ACTIVE.equals(status) && !STATUS_DISABLED.equals(status)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "状态只能为 ACTIVE 或 DISABLED");
        }
        SysUser user = requireUser(userId);
        if (STATUS_DISABLED.equals(status) && Objects.equals(actorId, userId)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "不能禁用当前登录的管理员账号");
        }
        if (status.equals(user.getStatus())) {
            return toItem(user);
        }

        SysUser patch = new SysUser();
        patch.setId(user.getId());
        patch.setStatus(status);
        userMapper.updateById(patch);
        user.setStatus(status);
        if (STATUS_DISABLED.equals(status)) {
            // 立即吊销已签发的访问令牌，不必等待令牌自然过期
            revocationService.revoke(user.getId());
        }

        auditService.record(actorId, "USER_STATUS_UPDATE", "USER", user.getId(),
                Map.of("status", status));
        return toItem(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public AdminUserItem updateMentor(Long actorId, Long userId, boolean mentorVerified) {
        SysUser user = requireUser(userId);
        if (ROLE_ADMIN.equals(user.getRoleCode())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "管理员账号不支持导师认证标记");
        }
        int flag = mentorVerified ? 1 : 0;
        if (user.getMentorVerified() != null && user.getMentorVerified() == flag) {
            return toItem(user);
        }

        SysUser patch = new SysUser();
        patch.setId(user.getId());
        patch.setMentorVerified(flag);
        userMapper.updateById(patch);
        user.setMentorVerified(flag);

        auditService.record(actorId, "USER_MENTOR_UPDATE", "USER", user.getId(),
                Map.of("mentorVerified", mentorVerified));
        return toItem(user);
    }

    /**
     * 重置密码：只把 BCrypt 散列写库，临时密码仅在本次响应中返回，
     * 审计与日志都不得出现明文密码。
     */
    @Transactional(rollbackFor = Exception.class)
    public ResetPasswordResponse resetPassword(Long actorId, Long userId) {
        SysUser user = requireUser(userId);
        String temporaryPassword = generateTemporaryPassword();

        SysUser patch = new SysUser();
        patch.setId(user.getId());
        patch.setPasswordHash(passwordEncoder.encode(temporaryPassword));
        userMapper.updateById(patch);

        auditService.record(actorId, "USER_PASSWORD_RESET", "USER", user.getId(),
                Map.of("email", user.getEmail()));
        return new ResetPasswordResponse(temporaryPassword);
    }

    // ---------------------------------------------------------------- 批量操作

    @Transactional(rollbackFor = Exception.class)
    public AdminUserBatchResult batchUpdateStatus(Long actorId, List<Long> userIds, String status) {
        if (!STATUS_ACTIVE.equals(status) && !STATUS_DISABLED.equals(status)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "状态只能为 ACTIVE 或 DISABLED");
        }
        List<Long> ids = normalizeBatchIds(userIds);
        int updated = 0;
        for (Long userId : ids) {
            if (Objects.equals(actorId, userId)) {
                continue;
            }
            SysUser user = userMapper.selectById(userId);
            if (user == null || isDeleted(user)) {
                continue;
            }
            if (!status.equals(user.getStatus())) {
                SysUser patch = new SysUser();
                patch.setId(userId);
                patch.setStatus(status);
                userMapper.updateById(patch);
                if (STATUS_DISABLED.equals(status)) {
                    revocationService.revoke(userId);
                }
            }
            updated++;
        }
        auditService.record(actorId, "USER_BATCH_STATUS_UPDATE", "USER", null,
                Map.of("status", status, "requested", ids.size(), "updated", updated));
        return new AdminUserBatchResult(updated, ids.size() - updated);
    }

    @Transactional(rollbackFor = Exception.class)
    public AdminUserBatchResult batchUpdateRole(Long actorId, List<Long> userIds, String roleCode) {
        String normalized = trimToNull(roleCode);
        if (normalized == null || !ROLES.contains(normalized.toUpperCase())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "角色只能为 USER 或 ADMIN");
        }
        String role = normalized.toUpperCase();
        List<Long> ids = normalizeBatchIds(userIds);
        int updated = 0;
        for (Long userId : ids) {
            if (Objects.equals(actorId, userId)) {
                continue;
            }
            SysUser user = userMapper.selectById(userId);
            if (user == null || isDeleted(user)) {
                continue;
            }
            if (!role.equals(user.getRoleCode())) {
                SysUser patch = new SysUser();
                patch.setId(userId);
                patch.setRoleCode(role);
                // 管理员账号不支持导师认证标记，提升为管理员时同步清理
                if (ROLE_ADMIN.equals(role)) {
                    patch.setMentorVerified(0);
                }
                userMapper.updateById(patch);
            }
            updated++;
        }
        auditService.record(actorId, "USER_BATCH_ROLE_UPDATE", "USER", null,
                Map.of("roleCode", role, "requested", ids.size(), "updated", updated));
        return new AdminUserBatchResult(updated, ids.size() - updated);
    }

    @Transactional(rollbackFor = Exception.class)
    public AdminUserBatchResult batchDelete(Long actorId, List<Long> userIds) {
        List<Long> ids = normalizeBatchIds(userIds);
        int updated = 0;
        for (Long userId : ids) {
            if (Objects.equals(actorId, userId)) {
                continue;
            }
            SysUser user = userMapper.selectById(userId);
            if (user == null || isDeleted(user)) {
                continue;
            }
            SysUser patch = new SysUser();
            patch.setId(userId);
            patch.setDeleted(userId);
            userMapper.updateById(patch);
            revocationService.revoke(userId);
            updated++;
        }
        auditService.record(actorId, "USER_BATCH_DELETE", "USER", null,
                Map.of("requested", ids.size(), "updated", updated));
        return new AdminUserBatchResult(updated, ids.size() - updated);
    }

    /** 批量操作统一去重、限流；当前管理员在调用方跳过，避免自锁 */
    private List<Long> normalizeBatchIds(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择要操作的账号");
        }
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择要操作的账号");
        }
        if (ids.size() > MAX_BATCH_SIZE) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "单次最多操作 " + MAX_BATCH_SIZE + " 个账号");
        }
        return ids;
    }

    private boolean isDeleted(SysUser user) {
        return user.getDeleted() != null && user.getDeleted() != 0L;
    }

    private SysUser requireUser(Long userId) {
        if (userId == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少用户标识");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null || (user.getDeleted() != null && user.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "用户不存在或已注销");
        }
        return user;
    }

    private String generateTemporaryPassword() {
        StringBuilder builder = new StringBuilder(TEMPORARY_PASSWORD_LENGTH);
        for (int index = 0; index < TEMPORARY_PASSWORD_LENGTH; index += 1) {
            builder.append(PASSWORD_ALPHABET.charAt(RANDOM.nextInt(PASSWORD_ALPHABET.length())));
        }
        return builder.toString();
    }

    private AdminUserItem toItem(SysUser user) {
        return new AdminUserItem(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getRoleCode(), user.getStatus(),
                user.getMentorVerified() != null && user.getMentorVerified() == 1,
                user.getResearchField(),
                user.getProfilePublic() != null && user.getProfilePublic() == 1,
                user.getCreatedAt(), user.getLastLoginAt());
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
