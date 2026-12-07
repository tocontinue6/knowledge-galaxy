package com.researchos.payment.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 创建套餐支付订单。paymentMethod 缺省为 SANDBOX 沙箱网关。
 */
public record PaymentOrderCreateRequest(
        @NotNull(message = "请选择套餐")
        Long planId,

        String paymentMethod
) {
}
