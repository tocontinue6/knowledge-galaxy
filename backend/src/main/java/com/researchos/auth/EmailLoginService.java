package com.researchos.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.auth.dto.AuthResponse;
import com.researchos.auth.dto.EmailCodeSendResponse;
import com.researchos.auth.mapper.EmailLoginCodeMapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 邮箱验证码登录：未注册邮箱验证通过后自动建号（无密码），已有账号直接登录。
 * 验证码只存散列，一次性使用，并限制重发频率与错误尝试次数。
 */
@Service
public class EmailLoginService {

    private static final Logger log = LoggerFactory.getLogger(EmailLoginService.class);
    private static final String SUCCESS_MESSAGE = "验证码已发送，请查收";

    private final EmailLoginCodeMapper codeMapper;
    private final SysUserMapper userMapper;
    private final AuthService authService;
    private final MailSender mailSender;
    private final MailProperties mailProperties;
    private final AuditService auditService;

    public EmailLoginService(EmailLoginCodeMapper codeMapper, SysUserMapper userMapper,
                             AuthService authService, MailSender mailSender,
                             MailProperties mailProperties, AuditService auditService) {
        this.codeMapper = codeMapper;
        this.userMapper = userMapper;
        this.authService = authService;
        this.mailSender = mailSender;
        this.mailProperties = mailProperties;
        this.auditService = auditService;
    }

    @Transactional(rollbackFor = Exception.class)
    public EmailCodeSendResponse request(String rawEmail) {
        String email = VerificationCodeSupport.normalizeEmail(rawEmail);
        LocalDateTime now = LocalDateTime.now();
        EmailLoginCode recent = latestUnused(email);
        boolean throttled = recent != null && recent.getCreatedAt() != null
                && recent.getCreatedAt().isAfter(now.minusSeconds(mailProperties.getResendSeconds()))
                && recent.getExpiresAt() != null && recent.getExpiresAt().isAfter(now);
        String debugCode = null;
        if (!throttled) {
            // 旧验证码全部作废，保证同一时间只有最新验证码有效
            codeMapper.update(null, new LambdaUpdateWrapper<EmailLoginCode>()
                    .eq(EmailLoginCode::getEmail, email)
                    .eq(EmailLoginCode::getUsed, 0)
                    .set(EmailLoginCode::getUsed, 1));
            String code = VerificationCodeSupport.generateCode();
            EmailLoginCode row = new EmailLoginCode();
            row.setEmail(email);
            row.setCodeHash(VerificationCodeSupport.hash(email, code));
            row.setAttempts(0);
            row.setUsed(0);
            row.setExpiresAt(now.plusMinutes(mailProperties.getCodeTtlMinutes()));
            codeMapper.insert(row);
            mailSender.sendLoginCode(email, code, mailProperties.getCodeTtlMinutes());
            if (mailProperties.isDebugCode()) {
                debugCode = code;
            }
            log.info("邮箱登录验证码已生成 email={}", maskEmail(email));
        }
        return new EmailCodeSendResponse(SUCCESS_MESSAGE, debugCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public AuthResponse login(String rawEmail, String code) {
        String email = VerificationCodeSupport.normalizeEmail(rawEmail);
        EmailLoginCode latest = latestUnused(email);
        if (latest == null || latest.getExpiresAt() == null
                || latest.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw invalidCode();
        }
        if (latest.getAttempts() != null && latest.getAttempts() >= mailProperties.getMaxAttempts()) {
            markUsed(latest.getId());
            throw invalidCode();
        }
        String expectedHash = VerificationCodeSupport.hash(email, code == null ? "" : code.trim());
        if (!MessageDigest.isEqual(expectedHash.getBytes(StandardCharsets.UTF_8),
                latest.getCodeHash().getBytes(StandardCharsets.UTF_8))) {
            int attempts = (latest.getAttempts() == null ? 0 : latest.getAttempts()) + 1;
            EmailLoginCode patch = new EmailLoginCode();
            patch.setId(latest.getId());
            patch.setAttempts(attempts);
            if (attempts >= mailProperties.getMaxAttempts()) {
                patch.setUsed(1);
            }
            codeMapper.updateById(patch);
            throw invalidCode();
        }
        markUsed(latest.getId());
        SysUser user = findByEmail(email);
        if (user == null) {
            user = new SysUser();
            user.setEmail(email);
            user.setPasswordHash(null);
            user.setDisplayName(displayNameOf(email));
            user.setRoleCode("USER");
            user.setStatus("ACTIVE");
            user.setLastLoginAt(LocalDateTime.now());
            userMapper.insert(user);
            auditService.record(user.getId(), "REGISTER", "USER", user.getId(),
                    Map.of("provider", "EMAIL_CODE"));
        } else {
            if (!"ACTIVE".equals(user.getStatus())) {
                throw new BusinessException(ResultCode.ACCOUNT_DISABLED);
            }
            SysUser touch = new SysUser();
            touch.setId(user.getId());
            touch.setLastLoginAt(LocalDateTime.now());
            userMapper.updateById(touch);
        }
        auditService.record(user.getId(), "LOGIN", "USER", user.getId(),
                Map.of("provider", "EMAIL_CODE"));
        log.info("用户通过邮箱验证码登录 userId={}", user.getId());
        return authService.issueTokensForUser(user.getId());
    }

    private EmailLoginCode latestUnused(String email) {
        return codeMapper.selectOne(new LambdaQueryWrapper<EmailLoginCode>()
                .eq(EmailLoginCode::getEmail, email)
                .eq(EmailLoginCode::getUsed, 0)
                .eq(EmailLoginCode::getDeleted, 0L)
                .orderByDesc(EmailLoginCode::getId)
                .last("LIMIT 1"));
    }

    private void markUsed(Long codeId) {
        EmailLoginCode patch = new EmailLoginCode();
        patch.setId(codeId);
        patch.setUsed(1);
        codeMapper.updateById(patch);
    }

    private SysUser findByEmail(String email) {
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEmail, email)
                .eq(SysUser::getDeleted, 0L)
                .last("LIMIT 1"));
        return users.isEmpty() ? null : users.get(0);
    }

    private BusinessException invalidCode() {
        return new BusinessException(ResultCode.PARAM_INVALID, "验证码无效或已过期");
    }

    private static String displayNameOf(String email) {
        int at = email.indexOf('@');
        String base = at > 0 ? email.substring(0, at) : email;
        return base.length() > 64 ? base.substring(0, 64) : base;
    }

    private static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***" + (at >= 0 ? email.substring(at) : "");
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
