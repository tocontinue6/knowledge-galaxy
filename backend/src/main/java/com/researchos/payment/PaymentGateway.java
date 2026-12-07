package com.researchos.payment;

/**
 * 支付网关抽象：当前提供沙箱实现，接入真实网关时新增实现类并在 PaymentService 中按 method 路由即可。
 */
public interface PaymentGateway {

    /** 网关标识，与订单 paymentMethod 一致 */
    String method();

    /** 返回收银台地址（真实网关通常返回第三方支付页） */
    String cashierUrl(PaymentOrder order);
}
