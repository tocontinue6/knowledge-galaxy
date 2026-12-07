package com.researchos.payment;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 支付宝网页支付网关（alipay.trade.page.pay）：使用 RSA2 对请求签名并拼接收银台跳转地址，
 * 异步通知按支付宝规则剔除 sign/sign_type 后验签。
 * 不引入支付宝 SDK，仅使用 JDK 自带 RSA；未配置密钥时下单会明确提示，不影响沙箱流程。
 */
@Component
public class AlipayPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(AlipayPaymentGateway.class);
    public static final String METHOD = "ALIPAY";
    private static final DateTimeFormatter TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AlipayProperties properties;

    public AlipayPaymentGateway(AlipayProperties properties) {
        this.properties = properties;
    }

    @Override
    public String method() {
        return METHOD;
    }

    @Override
    public String cashierUrl(PaymentOrder order) {
        requireConfigured();
        Map<String, String> params = new TreeMap<>();
        params.put("app_id", properties.getAppId());
        params.put("method", "alipay.trade.page.pay");
        params.put("format", "JSON");
        params.put("charset", "utf-8");
        params.put("sign_type", "RSA2");
        params.put("timestamp", LocalDateTime.now().format(TIMESTAMP_FORMAT));
        params.put("version", "1.0");
        if (notBlank(properties.getNotifyUrl())) {
            params.put("notify_url", properties.getNotifyUrl());
        }
        if (notBlank(properties.getReturnUrl())) {
            params.put("return_url", properties.getReturnUrl());
        }

        Map<String, Object> bizContent = new LinkedHashMap<>();
        bizContent.put("out_trade_no", order.getOrderNo());
        bizContent.put("product_code", "FAST_INSTANT_TRADE_PAY");
        bizContent.put("total_amount",
                order.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
        bizContent.put("subject", properties.getSubjectPrefix() + " · " + order.getPlanName());
        params.put("biz_content", JsonUtils.toJson(bizContent));

        String signContent = canonical(params);
        params.put("sign", sign(signContent));

        StringBuilder url = new StringBuilder(properties.getGatewayUrl());
        url.append(properties.getGatewayUrl().contains("?") ? '&' : '?');
        boolean first = true;
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (!first) {
                url.append('&');
            }
            first = false;
            url.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        return url.toString();
    }

    /**
     * 支付宝异步通知验签：剔除 sign、sign_type 后按参数名排序拼接，使用支付宝公钥验签。
     */
    public boolean verifyNotify(Map<String, String> params) {
        if (!properties.isConfigured() || params == null) {
            return false;
        }
        String sign = params.get("sign");
        if (sign == null || sign.isBlank()) {
            return false;
        }
        if (!properties.getAppId().equals(params.get("app_id"))) {
            log.warn("支付宝回调 app_id 不匹配，忽略该通知");
            return false;
        }
        Map<String, String> content = new TreeMap<>(params);
        content.remove("sign");
        content.remove("sign_type");
        return verify(canonical(content), sign);
    }

    public boolean isConfigured() {
        return properties.isConfigured();
    }

    private void requireConfigured() {
        if (!properties.isConfigured()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "支付宝支付尚未配置，请设置 ALIPAY_APP_ID、ALIPAY_PRIVATE_KEY、ALIPAY_PUBLIC_KEY 后重试");
        }
    }

    /** 参与签名的内容：过滤空值，按参数名升序拼成 k=v&k=v */
    private String canonical(Map<String, String> params) {
        StringBuilder builder = new StringBuilder();
        new TreeMap<>(params).forEach((key, value) -> {
            if (value == null || value.isEmpty()) {
                return;
            }
            if (builder.length() > 0) {
                builder.append('&');
            }
            builder.append(key).append('=').append(value);
        });
        return builder.toString();
    }

    private String sign(String content) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(parsePrivateKey(properties.getPrivateKey()));
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "支付宝签名失败，请检查应用私钥配置：" + ex.getMessage());
        }
    }

    private boolean verify(String content, String sign) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(parsePublicKey(properties.getAlipayPublicKey()));
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return signature.verify(Base64.getDecoder().decode(sign));
        } catch (Exception ex) {
            log.warn("支付宝回调验签失败：{}", ex.getMessage());
            return false;
        }
    }

    private PrivateKey parsePrivateKey(String raw) throws Exception {
        byte[] der = Base64.getDecoder().decode(cleanKey(raw));
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private PublicKey parsePublicKey(String raw) throws Exception {
        byte[] der = Base64.getDecoder().decode(cleanKey(raw));
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    /** 兼容带 PEM 头尾与换行的密钥文本 */
    private String cleanKey(String raw) {
        return raw.replaceAll("-----BEGIN [^-]+-----", "")
                .replaceAll("-----END [^-]+-----", "")
                .replaceAll("\\s", "");
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
