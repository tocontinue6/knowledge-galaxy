package com.researchos.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.auth.dto.AuthResponse;
import com.researchos.auth.dto.LoginRequest;
import com.researchos.auth.dto.RegisterRequest;
import com.researchos.auth.dto.UserProfileResponse;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * 认证用例：注册、登录、刷新、登出。
 * 刷新令牌一次性轮换，登出的访问令牌进 Redis 黑名单（TTL 等于剩余有效期）。
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String REFRESH_PREFIX = "auth:refresh:";
    private static final String BLACKLIST_PREFIX = "auth:blacklist:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final StringRedisTemplate redisTemplate;
    private final AuditService auditService;

    public AuthService(SysUserMapper userMapper, PasswordEncoder passwordEncoder,
                       JwtProvider jwtProvider, StringRedisTemplate redisTemplate,
                       AuditService auditService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtProvider = jwtProvider;
        this.redisTemplate = redisTemplate;
        this.auditService = auditService;
    }

    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (findByEmail(email) != null) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该邮箱已注册");
        }
        SysUser user = new SysUser();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(request.displayName().trim());
        user.setRoleCode("USER");
        user.setStatus("ACTIVE");
        userMapper.insert(user);
        log.info("用户注册成功 userId={}", user.getId());
        auditService.record(user.getId(), "REGISTER", "USER", user.getId(), Map.of("email", email));
        return issueTokens(user);
    }

    public AuthResponse login(LoginRequest request) {
        SysUser user = findByEmail(normalizeEmail(request.email()));
        // Zotero 首次登录自动创建的账号无密码，禁止用密码登录
        if (user == null || user.getPasswordHash() == null || user.getPasswordHash().isBlank()
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BusinessException(ResultCode.AUTH_INVALID_CREDENTIALS);
        }
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException(ResultCode.ACCOUNT_DISABLED);
        }
        SysUser touch = new SysUser();
        touch.setId(user.getId());
        touch.setLastLoginAt(LocalDateTime.now());
        userMapper.updateById(touch);
        auditService.record(user.getId(), "LOGIN", "USER", user.getId(), Map.of("email", user.getEmail()));
        return issueTokens(user);
    }

    public AuthResponse refresh(String refreshToken) {
        String key = REFRESH_PREFIX + refreshToken;
        String value = redisTemplate.opsForValue().get(key);
        if (value == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "登录状态已失效，请重新登录");
        }
        // 一次性轮换：旧刷新令牌立即作废
        redisTemplate.delete(key);

        SysUser user = findById(Long.valueOf(value));
        if (user == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "账号不存在或已注销");
        }
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException(ResultCode.ACCOUNT_DISABLED);
        }
        return issueTokens(user);
    }

    public void logout(String authorizationHeader, String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            redisTemplate.delete(REFRESH_PREFIX + refreshToken);
        }
        String token = extractToken(authorizationHeader);
        if (token == null) {
            return;
        }
        try {
            var claims = jwtProvider.parse(token);
            long remaining = claims.getExpiration().toInstant().getEpochSecond() - Instant.now().getEpochSecond();
            if (remaining > 0 && claims.getId() != null) {
                redisTemplate.opsForValue().set(BLACKLIST_PREFIX + claims.getId(), "1", Duration.ofSeconds(remaining));
            }
        } catch (Exception ex) {
            // 令牌已过期或非法时无需拉黑，登出仍然返回成功
            log.debug("登出时令牌不可解析，忽略黑名单写入");
        }
    }

    public UserProfileResponse me(Long userId) {
        SysUser user = findById(userId);
        if (user == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "账号不存在或已注销");
        }
        return toProfile(user);
    }

    /** 第三方登录（Zotero 等）换取令牌：复用统一签发与刷新令牌机制 */
    public AuthResponse issueTokensForUser(Long userId) {
        SysUser user = findById(userId);
        if (user == null) {
            throw new BusinessException(ResultCode.AUTH_REQUIRED, "账号不存在或已注销");
        }
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException(ResultCode.ACCOUNT_DISABLED);
        }
        return issueTokens(user);
    }

    /**
     * 更新个人科研档案由 settings 模块统一提供，避免出现两套资料写入逻辑。
     */
    private AuthResponse issueTokens(SysUser user) {
        JwtProvider.IssuedToken access = jwtProvider.issueAccessToken(user.getId(), user.getRoleCode());

        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        redisTemplate.opsForValue().set(REFRESH_PREFIX + refreshToken, String.valueOf(user.getId()),
                Duration.ofSeconds(jwtProvider.refreshTtlSeconds()));

        return new AuthResponse(access.token(), refreshToken, jwtProvider.accessTtlSeconds(), toProfile(user));
    }

    private SysUser findByEmail(String email) {
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEmail, email)
                .eq(SysUser::getDeleted, 0L)
                .last("LIMIT 1"));
        return users.isEmpty() ? null : users.get(0);
    }

    private SysUser findById(Long userId) {
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .eq(SysUser::getDeleted, 0L)
                .last("LIMIT 1"));
        return users.isEmpty() ? null : users.get(0);
    }

    private UserProfileResponse toProfile(SysUser user) {
        boolean mentorVerified = user.getMentorVerified() != null && user.getMentorVerified() == 1;
        boolean profilePublic = user.getProfilePublic() != null && user.getProfilePublic() == 1;
        return new UserProfileResponse(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getRoleCode(), user.getStatus(), mentorVerified, user.getResearchField(),
                user.getResearchInterests(), user.getBio(), profilePublic);
    }

    private String extractToken(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            return null;
        }
        String token = authorizationHeader.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    private String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase();
    }
}
