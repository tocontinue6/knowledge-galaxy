package com.researchos.payment;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.payment.dto.PaymentOrderCreateRequest;
import com.researchos.payment.dto.PaymentOrderResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 套餐支付接口：下单、沙箱支付确认、取消、订单查询与支付宝异步通知。
 */
@Tag(name = "套餐支付")
@RestController
@RequestMapping("/api/v1/payment")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @Operation(summary = "创建套餐支付订单")
    @WebLog
    @PostMapping("/orders")
    public Result<PaymentOrderResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                               @Valid @RequestBody PaymentOrderCreateRequest request) {
        return Result.success(paymentService.create(principal.userId(), request));
    }

    @Operation(summary = "我的支付订单")
    @WebLog
    @GetMapping("/orders")
    public Result<PageResult<PaymentOrderResponse>> myOrders(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(paymentService.myOrders(principal.userId(), pageNum, pageSize));
    }

    @Operation(summary = "订单详情")
    @WebLog
    @GetMapping("/orders/{orderNo}")
    public Result<PaymentOrderResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable String orderNo) {
        return Result.success(paymentService.get(principal.userId(), orderNo));
    }

    @Operation(summary = "沙箱支付确认（真实网关接入后由异步回调替代）")
    @WebLog
    @PostMapping("/orders/{orderNo}/pay")
    public Result<PaymentOrderResponse> pay(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable String orderNo) {
        return Result.success(paymentService.pay(principal.userId(), orderNo));
    }

    @Operation(summary = "取消未支付订单")
    @WebLog
    @PostMapping("/orders/{orderNo}/cancel")
    public Result<PaymentOrderResponse> cancel(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable String orderNo) {
        return Result.success(paymentService.cancel(principal.userId(), orderNo));
    }

    /**
     * 支付宝异步通知：匿名入口，验签失败或处理异常返回 failure 让支付宝重试。
     */
    @Operation(summary = "支付宝异步支付通知")
    @PostMapping("/alipay/notify")
    public String alipayNotify(@RequestParam Map<String, String> params) {
        return paymentService.handleAlipayNotify(params) ? "success" : "failure";
    }
}
