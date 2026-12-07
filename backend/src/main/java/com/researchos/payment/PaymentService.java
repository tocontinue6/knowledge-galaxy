package com.researchos.payment;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.notification.NotificationService;
import com.researchos.payment.dto.PaymentOrderCreateRequest;
import com.researchos.payment.dto.PaymentOrderResponse;
import com.researchos.payment.mapper.PaymentOrderMapper;
import com.researchos.quota.AiPlan;
import com.researchos.quota.QuotaService;
import com.researchos.quota.mapper.AiPlanMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 套餐支付用例：下单、沙箱支付确认、取消与订单查询。
 * 支付成功统一调用 QuotaService 开通套餐，保证"支付"与"额度"只有一条生效路径。
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final int MAX_PAGE_SIZE = 100;
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_PAID = "PAID";
    private static final String STATUS_CANCELLED = "CANCELLED";

    private final PaymentOrderMapper orderMapper;
    private final AiPlanMapper planMapper;
    private final QuotaService quotaService;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final List<PaymentGateway> gateways;
    private final AlipayPaymentGateway alipayGateway;

    public PaymentService(PaymentOrderMapper orderMapper, AiPlanMapper planMapper,
                          QuotaService quotaService, NotificationService notificationService,
                          AuditService auditService, List<PaymentGateway> gateways,
                          AlipayPaymentGateway alipayGateway) {
        this.orderMapper = orderMapper;
        this.planMapper = planMapper;
        this.quotaService = quotaService;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.gateways = gateways;
        this.alipayGateway = alipayGateway;
    }

    @Transactional(rollbackFor = Exception.class)
    public PaymentOrderResponse create(Long userId, PaymentOrderCreateRequest request) {
        if (request == null || request.planId() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择要购买的套餐");
        }
        AiPlan plan = planMapper.selectById(request.planId());
        if (plan == null || (plan.getDeleted() != null && plan.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "套餐不存在或已下架");
        }
        if (plan.getActive() == null || plan.getActive() != 1) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该套餐已下架，暂时无法购买");
        }
        String method = normalizeMethod(request.paymentMethod());
        PaymentGateway gateway = gateways.stream()
                .filter(item -> item.method().equals(method))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ResultCode.PARAM_INVALID,
                        "不支持的支付方式：" + method));

        PaymentOrder order = new PaymentOrder();
        order.setOrderNo("KG" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT));
        order.setUserId(userId);
        order.setPlanId(plan.getId());
        order.setPlanName(plan.getName());
        order.setAmount(plan.getPrice() == null ? BigDecimal.ZERO : plan.getPrice());
        order.setPaymentMethod(method);
        order.setStatus(STATUS_PENDING);
        order.setCashierUrl(gateway.cashierUrl(order));
        orderMapper.insert(order);
        auditService.record(userId, "PAYMENT_ORDER_CREATE", "PAYMENT_ORDER", order.getId(),
                Map.of("orderNo", order.getOrderNo(), "planId", plan.getId(),
                        "amount", order.getAmount()));

        // 0 元套餐无需收银台，直接完成开通
        if (order.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return markPaid(order, "FREE-" + order.getOrderNo());
        }
        return toResponse(orderMapper.selectById(order.getId()));
    }

    @Transactional(rollbackFor = Exception.class)
    public PaymentOrderResponse pay(Long userId, String orderNo) {
        PaymentOrder order = requireOwned(orderNo, userId);
        if (STATUS_PAID.equals(order.getStatus())) {
            return toResponse(order);
        }
        if (STATUS_CANCELLED.equals(order.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "订单已取消，请重新下单");
        }
        if (AlipayPaymentGateway.METHOD.equals(order.getPaymentMethod())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT,
                    "支付宝订单请在收银台完成支付，开通结果以支付宝异步通知为准");
        }
        return markPaid(order, "SBX-" + System.currentTimeMillis());
    }

    /**
     * 支付宝异步通知处理：验签 -> 校验金额与渠道 -> 幂等开通套餐。
     * 返回 true 时由接口输出 success，支付宝不再重试；任何异常都返回 false 触发重试。
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean handleAlipayNotify(Map<String, String> params) {
        if (!alipayGateway.verifyNotify(params)) {
            log.warn("支付宝异步通知验签失败，忽略");
            return false;
        }
        String orderNo = params.get("out_trade_no");
        PaymentOrder order = orderNo == null ? null : orderMapper.selectOne(
                new LambdaQueryWrapper<PaymentOrder>()
                        .eq(PaymentOrder::getOrderNo, orderNo)
                        .eq(PaymentOrder::getDeleted, 0L)
                        .last("LIMIT 1"));
        if (order == null || !AlipayPaymentGateway.METHOD.equals(order.getPaymentMethod())) {
            log.warn("支付宝异步通知未匹配到订单 orderNo={}", orderNo);
            return false;
        }
        String tradeStatus = params.get("trade_status");
        if ("TRADE_CLOSED".equals(tradeStatus)) {
            if (STATUS_PENDING.equals(order.getStatus())) {
                PaymentOrder patch = new PaymentOrder();
                patch.setId(order.getId());
                patch.setStatus(STATUS_CANCELLED);
                orderMapper.updateById(patch);
            }
            return true;
        }
        if (!"TRADE_SUCCESS".equals(tradeStatus) && !"TRADE_FINISHED".equals(tradeStatus)) {
            return true;
        }
        String totalAmount = params.get("total_amount");
        if (totalAmount != null) {
            try {
                if (new BigDecimal(totalAmount).compareTo(order.getAmount()) != 0) {
                    log.warn("支付宝异步通知金额不一致 orderNo={} notify={} expect={}",
                            orderNo, totalAmount, order.getAmount());
                    return false;
                }
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        if (STATUS_PAID.equals(order.getStatus())) {
            return true;
        }
        markPaid(order, params.get("trade_no"));
        return true;
    }

    @Transactional(rollbackFor = Exception.class)
    public PaymentOrderResponse cancel(Long userId, String orderNo) {
        PaymentOrder order = requireOwned(orderNo, userId);
        if (STATUS_PAID.equals(order.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "订单已支付，不能取消");
        }
        if (STATUS_CANCELLED.equals(order.getStatus())) {
            return toResponse(order);
        }
        PaymentOrder patch = new PaymentOrder();
        patch.setId(order.getId());
        patch.setStatus(STATUS_CANCELLED);
        orderMapper.updateById(patch);
        auditService.record(userId, "PAYMENT_ORDER_CANCEL", "PAYMENT_ORDER", order.getId(),
                Map.of("orderNo", orderNo));
        return toResponse(orderMapper.selectById(order.getId()));
    }

    public PaymentOrderResponse get(Long userId, String orderNo) {
        return toResponse(requireOwned(orderNo, userId));
    }

    public PageResult<PaymentOrderResponse> myOrders(Long userId, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<PaymentOrder> page = orderMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<PaymentOrder>()
                        .eq(PaymentOrder::getUserId, userId)
                        .eq(PaymentOrder::getDeleted, 0L)
                        .orderByDesc(PaymentOrder::getId));
        return new PageResult<>(page.getRecords().stream().map(this::toResponse).toList(),
                page.getTotal(), safePageNum, safePageSize);
    }

    /**
     * 条件更新保证同一订单只会开通一次：并发支付时只有一个请求能把 PENDING 改为 PAID。
     */
    private PaymentOrderResponse markPaid(PaymentOrder order, String transactionId) {
        int updated = orderMapper.update(null, new LambdaUpdateWrapper<PaymentOrder>()
                .eq(PaymentOrder::getId, order.getId())
                .eq(PaymentOrder::getStatus, STATUS_PENDING)
                .set(PaymentOrder::getStatus, STATUS_PAID)
                .set(PaymentOrder::getTransactionId, transactionId)
                .set(PaymentOrder::getPaidAt, LocalDateTime.now()));
        if (updated == 0) {
            PaymentOrder current = orderMapper.selectById(order.getId());
            if (current != null && STATUS_PAID.equals(current.getStatus())) {
                return toResponse(current);
            }
            throw new BusinessException(ResultCode.STATE_CONFLICT, "订单状态已变更，请刷新后重试");
        }
        quotaService.subscribe(order.getUserId(), order.getPlanId());
        notificationService.notify(order.getUserId(), NotificationService.TYPE_SYSTEM,
                "套餐已开通",
                "你购买的「" + order.getPlanName() + "」已支付成功，当月 AI 额度已更新。",
                "PAYMENT_ORDER", order.getId());
        auditService.record(order.getUserId(), "PAYMENT_ORDER_PAID", "PAYMENT_ORDER", order.getId(),
                Map.of("orderNo", order.getOrderNo(), "transactionId", transactionId));
        return toResponse(orderMapper.selectById(order.getId()));
    }

    private PaymentOrder requireOwned(String orderNo, Long userId) {
        if (orderNo == null || orderNo.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少订单号");
        }
        PaymentOrder order = orderMapper.selectOne(new LambdaQueryWrapper<PaymentOrder>()
                .eq(PaymentOrder::getOrderNo, orderNo.trim())
                .eq(PaymentOrder::getDeleted, 0L)
                .last("LIMIT 1"));
        if (order == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "订单不存在");
        }
        if (!order.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该订单");
        }
        return order;
    }

    private String normalizeMethod(String method) {
        String value = method == null || method.isBlank() ? SandboxPaymentGateway.METHOD : method.trim();
        return value.toUpperCase(Locale.ROOT);
    }

    private PaymentOrderResponse toResponse(PaymentOrder order) {
        return new PaymentOrderResponse(order.getId(), order.getOrderNo(), order.getPlanId(),
                order.getPlanName(), order.getAmount(), order.getPaymentMethod(), order.getStatus(),
                order.getCashierUrl(), order.getTransactionId(), order.getPaidAt(),
                order.getCreatedAt());
    }
}
