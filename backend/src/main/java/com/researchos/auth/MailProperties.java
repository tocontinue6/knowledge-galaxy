package com.researchos.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 邮件与验证码配置。未接入真实 SMTP 时由日志邮件发送器输出验证码，debugCode 控制是否随响应返回。
 */
@Component
@ConfigurationProperties(prefix = "app.mail")
public class MailProperties {

    private boolean debugCode = true;
    private int codeTtlMinutes = 10;
    private int resendSeconds = 60;
    private int maxAttempts = 5;

    public boolean isDebugCode() {
        return debugCode;
    }

    public void setDebugCode(boolean debugCode) {
        this.debugCode = debugCode;
    }

    public int getCodeTtlMinutes() {
        return codeTtlMinutes;
    }

    public void setCodeTtlMinutes(int codeTtlMinutes) {
        this.codeTtlMinutes = codeTtlMinutes;
    }

    public int getResendSeconds() {
        return resendSeconds;
    }

    public void setResendSeconds(int resendSeconds) {
        this.resendSeconds = resendSeconds;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }
}
