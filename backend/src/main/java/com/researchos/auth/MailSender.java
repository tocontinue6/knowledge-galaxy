package com.researchos.auth;

/**
 * 邮件发送抽象：当前使用日志实现，接入真实邮件服务时新增实现即可。
 */
public interface MailSender {

    void sendPasswordResetCode(String email, String code, int ttlMinutes);
}
