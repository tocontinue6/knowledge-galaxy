package com.researchos.payment;

import org.springframework.stereotype.Component;

/**
 * 沙箱支付网关：不连接真实支付渠道，收银台由站内页面模拟确认支付。
 * 订单与开通逻辑与真实网关完全一致，后续替换只需新增 PaymentGateway 实现。
 */
@Component
public class SandboxPaymentGateway implements PaymentGateway {

    public static final String METHOD = "SANDBOX";

    @Override
    public String method() {
        return METHOD;
    }

    @Override
    public String cashierUrl(PaymentOrder order) {
        return "/cashier/" + order.getOrderNo();
    }
}
