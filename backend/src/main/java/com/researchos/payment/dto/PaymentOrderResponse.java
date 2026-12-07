package com.researchos.payment.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付订单响应。cashierUrl 为收银台地址，沙箱网关下由前端直接打开模拟支付。
 */
public record PaymentOrderResponse(
        Long id,
        String orderNo,
        Long planId,
        String planName,
        BigDecimal amount,
        String paymentMethod,
        String status,
        String cashierUrl,
        String transactionId,
        LocalDateTime paidAt,
        LocalDateTime createdAt
) {
}
