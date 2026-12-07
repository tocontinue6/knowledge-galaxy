package com.researchos.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 支付宝网页支付配置。未配置 appId/应用私钥/支付宝公钥时自动视为未启用，
 * 用户仍可使用沙箱网关完成演示流程。
 */
@Component
@ConfigurationProperties(prefix = "app.payment.alipay")
public class AlipayProperties {

    private String appId = "";
    private String privateKey = "";
    private String alipayPublicKey = "";
    private String gatewayUrl = "https://openapi.alipay.com/gateway.do";
    private String notifyUrl = "";
    private String returnUrl = "";
    private String subjectPrefix = "Knowledge Galaxy 套餐";

    public boolean isConfigured() {
        return notBlank(appId) && notBlank(privateKey) && notBlank(alipayPublicKey);
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }

    public String getPrivateKey() {
        return privateKey;
    }

    public void setPrivateKey(String privateKey) {
        this.privateKey = privateKey;
    }

    public String getAlipayPublicKey() {
        return alipayPublicKey;
    }

    public void setAlipayPublicKey(String alipayPublicKey) {
        this.alipayPublicKey = alipayPublicKey;
    }

    public String getGatewayUrl() {
        return gatewayUrl;
    }

    public void setGatewayUrl(String gatewayUrl) {
        this.gatewayUrl = gatewayUrl;
    }

    public String getNotifyUrl() {
        return notifyUrl;
    }

    public void setNotifyUrl(String notifyUrl) {
        this.notifyUrl = notifyUrl;
    }

    public String getReturnUrl() {
        return returnUrl;
    }

    public void setReturnUrl(String returnUrl) {
        this.returnUrl = returnUrl;
    }

    public String getSubjectPrefix() {
        return subjectPrefix;
    }

    public void setSubjectPrefix(String subjectPrefix) {
        this.subjectPrefix = subjectPrefix;
    }
}
