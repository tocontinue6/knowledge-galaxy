package com.researchos.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.auth.dto.ForgotPasswordRequest;
import com.researchos.auth.dto.ForgotPasswordResponse;
import com.researchos.auth.dto.ResetPasswordRequest;
import com.researchos.auth.mapper.PasswordResetCodeMapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * 邮箱找回密码：申请验证码与使用验证码重置密码。
 * 申请接口不区分邮箱是否注册，避免账号枚举；验证码只存散列，并限制重发频率与错误次数。
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String SUCCESS_MESSAGE = "如果该邮箱已注册，验证码已发送，请查收";

    private final SysUserMapper userMapper;
    private final PasswordResetCodeMapper codeMapper;
    private final PasswordEncoder passwordEncoder;
    private final TokenRevocationService revocationService;
    private final MailSender mailSender;
    private final MailProperties mailProperties;
    private final AuditService auditService;

    public PasswordResetService(SysUserMapper userMapper, PasswordResetCodeMapper codeMapper,
                                PasswordEncoder passwordEncoder,
                                TokenRevocationService revocationService, MailSender mailSender,
                                MailProperties mailProperties, AuditService auditService) {
        this.userMapper = userMapper;
        this.codeMapper = codeMapper;
        this.passwordEncoder = passwordEncoder;
        this.revocationService = revocationService;
        this.mailSender = mailSender;
        this.mailProperties = mailProperties;
        this.auditService = auditService;
    }

    @Transactional(rollbackFor = Exception.class)
    public ForgotPasswordResponse request(ForgotPasswordRequest request) {
        String email = normalizeEmail(request.email());
        SysUser user = findUser(email);
        String debugCode = null;
        if (user != null) {
            LocalDateTime now = LocalDateTime.now();
            PasswordResetCode recent = codeMapper.selectOne(new LambdaQueryWrapper<PasswordResetCode>()
                    .eq(PasswordResetCode::getEmail, email)
                    .eq(PasswordResetCode::getUsed, 0)
                    .eq(PasswordResetCode::getDeleted, 0L)
                    .orderByDesc(PasswordResetCode::getId)
                    .last("LIMIT 1"));
            boolean throttled = recent != null && recent.getCreatedAt() != null
                    && recent.getCreatedAt().isAfter(now.minusSeconds(mailProperties.getResendSeconds()))
                    && recent.getExpiresAt() != null && recent.getExpiresAt().isAfter(now);
            if (!throttled) {
                // 旧验证码全部作废，保证同一时间只有最新验证码有效
                codeMapper.update(null, new LambdaUpdateWrapper<PasswordResetCode>()
                        .eq(PasswordResetCode::getUserId, user.getId())
                        .eq(PasswordResetCode::getUsed, 0)
                        .set(PasswordResetCode::getUsed, 1));

                String code = generateCode();
                PasswordResetCode row = new PasswordResetCode();
                row.setUserId(user.getId());
                row.setEmail(email);
                row.setCodeHash(hash(email, code));
                row.setAttempts(0);
                row.setUsed(0);
                row.setExpiresAt(now.plusMinutes(mailProperties.getCodeTtlMinutes()));
                codeMapper.insert(row);
                mailSender.sendPasswordResetCode(email, code, mailProperties.getCodeTtlMinutes());
                if (mailProperties.isDebugCode()) {
                    debugCode = code;
                }
                auditService.record(user.getId(), "PASSWORD_RESET_REQUEST", "USER", user.getId(),
                        Map.of("email", email));
                log.info("找回密码验证码已生成 userId={}", user.getId());
            }
        }
        return new ForgotPasswordResponse(SUCCESS_MESSAGE, debugCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public void reset(ResetPasswordRequest request) {
        String email = normalizeEmail(request.email());
        SysUser user = findUser(email);
        if (user == null) {
            throw invalidCode();
        }
        PasswordResetCode latest = codeMapper.selectOne(new LambdaQueryWrapper<PasswordResetCode>()
                .eq(PasswordResetCode::getEmail, email)
                .eq(PasswordResetCode::getUsed, 0)
                .eq(PasswordResetCode::getDeleted, 0L)
                .orderByDesc(PasswordResetCode::getId)
                .last("LIMIT 1"));
        if (latest == null || latest.getExpiresAt() == null
                || latest.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw invalidCode();
        }
        if (latest.getAttempts() != null && latest.getAttempts() >= mailProperties.getMaxAttempts()) {
            markUsed(latest.getId());
            throw invalidCode();
        }
        if (!hash(email, request.code()).equals(latest.getCodeHash())) {
            int attempts = (latest.getAttempts() == null ? 0 : latest.getAttempts()) + 1;
            PasswordResetCode patch = new PasswordResetCode();
            patch.setId(latest.getId());
            patch.setAttempts(attempts);
            if (attempts >= mailProperties.getMaxAttempts()) {
                patch.setUsed(1);
            }
            codeMapper.updateById(patch);
            throw invalidCode();
        }

        SysUser userPatch = new SysUser();
        userPatch.setId(user.getId());
        userPatch.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userMapper.updateById(userPatch);

        markUsed(latest.getId());
        codeMapper.update(null, new LambdaUpdateWrapper<PasswordResetCode>()
                .eq(PasswordResetCode::getUserId, user.getId())
                .eq(PasswordResetCode::getUsed, 0)
                .set(PasswordResetCode::getUsed, 1));
        // 密码变更后立即使已签发的访问令牌失效
        revocationService.revoke(user.getId());
        auditService.record(user.getId(), "PASSWORD_RESET", "USER", user.getId(),
                Map.of("email", email));
        log.info("用户通过邮箱验证码重置密码 userId={}", user.getId());
    }

    private void markUsed(Long codeId) {
        PasswordResetCode patch = new PasswordResetCode();
        patch.setId(codeId);
        patch.setUsed(1);
        codeMapper.updateById(patch);
    }

    private SysUser findUser(String email) {
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEmail, email)
                .eq(SysUser::getDeleted, 0L)
                .last("LIMIT 1"));
        return users.isEmpty() ? null : users.get(0);
    }

    private BusinessException invalidCode() {
        return new BusinessException(ResultCode.PARAM_INVALID, "验证码无效或已过期");
    }

    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }

    private String generateCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    private String hash(String email, String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((email + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (Exception ex) {
            throw new IllegalStateException("验证码散列失败", ex);
        }
    }
}
