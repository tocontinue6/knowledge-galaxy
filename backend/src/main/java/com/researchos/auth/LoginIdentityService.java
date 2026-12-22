package com.researchos.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.auth.dto.LoginIdentitiesResponse;
import com.researchos.auth.dto.LoginIdentityResponse;
import com.researchos.auth.mapper.SysUserIdentityMapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 第三方登录身份统一管理：登录建号/绑定、身份列表与解绑保护。
 * 支持 ZOTERO / GOOGLE / GITHUB；解绑时必须保留至少一种可用登录方式（登录邮箱或其他第三方身份）。
 */
@Service
public class LoginIdentityService {

    public static final String PROVIDER_ZOTERO = "ZOTERO";
    public static final String PROVIDER_GOOGLE = "GOOGLE";
    public static final String PROVIDER_GITHUB = "GITHUB";
    private static final Set<String> SUPPORTED_PROVIDERS =
            Set.of(PROVIDER_ZOTERO, PROVIDER_GOOGLE, PROVIDER_GITHUB);

    private final SysUserIdentityMapper identityMapper;
    private final SysUserMapper userMapper;
    private final AuditService auditService;

    public LoginIdentityService(SysUserIdentityMapper identityMapper, SysUserMapper userMapper,
                                AuditService auditService) {
        this.identityMapper = identityMapper;
        this.userMapper = userMapper;
        this.auditService = auditService;
    }

    public LoginIdentitiesResponse list(Long userId) {
        SysUser user = requireActiveUser(userId);
        List<LoginIdentityResponse> identities = findIdentities(userId).stream()
                .map(row -> new LoginIdentityResponse(row.getId(), row.getProvider(),
                        row.getProviderUserId(), row.getProviderUsername(), row.getCreatedAt()))
                .toList();
        return new LoginIdentitiesResponse(identities, hasPassword(user), hasEmail(user));
    }

    /** 解绑指定第三方登录身份：必须保留至少一种其他可用登录方式 */
    @Transactional(rollbackFor = Exception.class)
    public void unbind(Long userId, String provider) {
        String normalized = normalizeProvider(provider);
        SysUser user = requireActiveUser(userId);
        List<SysUserIdentity> identities = identityMapper.selectList(new LambdaQueryWrapper<SysUserIdentity>()
                .eq(SysUserIdentity::getUserId, userId)
                .eq(SysUserIdentity::getProvider, normalized)
                .eq(SysUserIdentity::getDeleted, 0L)
                .orderByAsc(SysUserIdentity::getId));
        if (identities.isEmpty()) {
            return;
        }
        long otherIdentities = identityMapper.selectCount(new LambdaQueryWrapper<SysUserIdentity>()
                .eq(SysUserIdentity::getUserId, userId)
                .ne(SysUserIdentity::getProvider, normalized)
                .eq(SysUserIdentity::getDeleted, 0L));
        // 有登录邮箱即可使用邮箱验证码登录，无需强制设置密码
        if (!hasEmail(user) && otherIdentities == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "请先设置登录邮箱或保留其他登录方式，再解绑该登录");
        }
        for (SysUserIdentity identity : identities) {
            SysUserIdentity patch = new SysUserIdentity();
            patch.setId(identity.getId());
            patch.setDeleted(identity.getId());
            identityMapper.updateById(patch);
        }
        auditService.record(userId, normalized + "_UNBIND", "USER", userId,
                Map.of("count", identities.size()));
    }

    /**
     * 第三方登录统一入口：已有身份直接登录；无身份时按已验证邮箱复用账号或自动建号，并写入身份映射。
     * 返回 ResearchOS 用户 ID。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long loginWithIdentity(String provider, String providerUserId, String providerUsername,
                                  String email, String displayName) {
        String normalizedProvider = normalizeProvider(provider);
        SysUserIdentity existing = findIdentity(normalizedProvider, providerUserId);
        if (existing != null) {
            Long userId = existing.getUserId();
            SysUser user = requireActiveUser(userId);
            if (isNotBlank(providerUsername) && !providerUsername.equals(existing.getProviderUsername())) {
                SysUserIdentity patch = new SysUserIdentity();
                patch.setId(existing.getId());
                patch.setProviderUsername(providerUsername);
                identityMapper.updateById(patch);
            }
            touchLastLogin(userId);
            auditService.record(userId, "LOGIN", "USER", userId, Map.of("provider", normalizedProvider));
            return userId;
        }
        String normalizedEmail = isNotBlank(email) ? email.trim().toLowerCase() : null;
        SysUser user = normalizedEmail == null ? null : findByEmail(normalizedEmail);
        boolean created = false;
        if (user == null) {
            user = new SysUser();
            user.setEmail(normalizedEmail);
            user.setPasswordHash(null);
            user.setDisplayName(displayNameOf(displayName, normalizedProvider, providerUserId));
            user.setRoleCode("USER");
            user.setStatus("ACTIVE");
            user.setLastLoginAt(LocalDateTime.now());
            userMapper.insert(user);
            created = true;
            auditService.record(user.getId(), "REGISTER", "USER", user.getId(),
                    Map.of("provider", normalizedProvider));
        } else {
            if (!"ACTIVE".equals(user.getStatus())) {
                throw new BusinessException(ResultCode.ACCOUNT_DISABLED);
            }
            touchLastLogin(user.getId());
        }
        SysUserIdentity identity = new SysUserIdentity();
        identity.setUserId(user.getId());
        identity.setProvider(normalizedProvider);
        identity.setProviderUserId(providerUserId);
        identity.setProviderUsername(providerUsername);
        identityMapper.insert(identity);
        Long userId = user.getId();
        if (created) {
            auditService.record(userId, normalizedProvider + "_LOGIN_REGISTER", "USER", userId,
                    Map.of("providerUserId", providerUserId));
        } else {
            auditService.record(userId, "LOGIN", "USER", userId,
                    Map.of("provider", normalizedProvider));
        }
        return userId;
    }

    /** 已登录用户绑定第三方身份：同一身份不能重复绑定到其他账号 */
    @Transactional(rollbackFor = Exception.class)
    public void bindIdentity(Long userId, String provider, String providerUserId, String providerUsername) {
        String normalizedProvider = normalizeProvider(provider);
        requireActiveUser(userId);
        SysUserIdentity existing = findIdentity(normalizedProvider, providerUserId);
        if (existing != null) {
            if (!existing.getUserId().equals(userId)) {
                throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED,
                        "该 " + providerLabel(normalizedProvider) + " 账号已绑定其他 ResearchOS 账号，不能重复绑定");
            }
            if (isNotBlank(providerUsername) && !providerUsername.equals(existing.getProviderUsername())) {
                SysUserIdentity patch = new SysUserIdentity();
                patch.setId(existing.getId());
                patch.setProviderUsername(providerUsername);
                identityMapper.updateById(patch);
            }
        } else {
            SysUserIdentity identity = new SysUserIdentity();
            identity.setUserId(userId);
            identity.setProvider(normalizedProvider);
            identity.setProviderUserId(providerUserId);
            identity.setProviderUsername(providerUsername);
            identityMapper.insert(identity);
        }
        auditService.record(userId, normalizedProvider + "_BIND", "USER", userId,
                Map.of("providerUserId", providerUserId));
    }

    public SysUser requireActiveUser(Long userId) {
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .eq(SysUser::getDeleted, 0L)
                .last("LIMIT 1"));
        if (user == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "账号不存在或已注销");
        }
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException(ResultCode.ACCOUNT_DISABLED);
        }
        return user;
    }

    public SysUserIdentity findIdentity(String provider, String providerUserId) {
        List<SysUserIdentity> rows = identityMapper.selectList(new LambdaQueryWrapper<SysUserIdentity>()
                .eq(SysUserIdentity::getProvider, provider)
                .eq(SysUserIdentity::getProviderUserId, providerUserId)
                .eq(SysUserIdentity::getDeleted, 0L)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<SysUserIdentity> findIdentities(Long userId) {
        return identityMapper.selectList(new LambdaQueryWrapper<SysUserIdentity>()
                .eq(SysUserIdentity::getUserId, userId)
                .eq(SysUserIdentity::getDeleted, 0L)
                .orderByAsc(SysUserIdentity::getId));
    }

    private SysUser findByEmail(String email) {
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEmail, email)
                .eq(SysUser::getDeleted, 0L)
                .last("LIMIT 1"));
        return users.isEmpty() ? null : users.get(0);
    }

    private void touchLastLogin(Long userId) {
        SysUser touch = new SysUser();
        touch.setId(userId);
        touch.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(touch);
    }

    private static String normalizeProvider(String provider) {
        String normalized = provider == null ? "" : provider.trim().toUpperCase();
        if (!SUPPORTED_PROVIDERS.contains(normalized)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的登录方式");
        }
        return normalized;
    }

    private static String providerLabel(String provider) {
        return switch (provider) {
            case PROVIDER_GOOGLE -> "Google";
            case PROVIDER_GITHUB -> "GitHub";
            case PROVIDER_ZOTERO -> "Zotero";
            default -> provider;
        };
    }

    private static String displayNameOf(String displayName, String provider, String providerUserId) {
        String base = isNotBlank(displayName) ? displayName.trim() : providerLabel(provider) + " 用户 " + providerUserId;
        return base.length() > 64 ? base.substring(0, 64) : base;
    }

    private static boolean hasPassword(SysUser user) {
        return user.getPasswordHash() != null && !user.getPasswordHash().isBlank();
    }

    private static boolean hasEmail(SysUser user) {
        return user.getEmail() != null && !user.getEmail().isBlank();
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }
}
