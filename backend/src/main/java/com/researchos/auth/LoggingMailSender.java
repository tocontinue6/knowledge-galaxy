package com.researchos.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 日志邮件发送器：没有 SMTP 配置时把验证码写入服务端日志，便于本地联调。
 * 生产环境应替换为真实邮件实现，并关闭 app.mail.debug-code。
 */
@Component
public class LoggingMailSender implements MailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingMailSender.class);

    @Override
    public void sendPasswordResetCode(String email, String code, int ttlMinutes) {
        log.info("【找回密码】邮箱 {} 的验证码为 {}，{} 分钟内有效", email, code, ttlMinutes);
    }

    @Override
    public void sendLoginCode(String email, String code, int ttlMinutes) {
        log.info("【邮箱登录】邮箱 {} 的验证码为 {}，{} 分钟内有效", email, code, ttlMinutes);
    }
}
