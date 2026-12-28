package com.researchos.model;

import com.researchos.auth.AuthPrincipal;
import com.researchos.observability.ModelCallContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 平台默认模型客户端守卫：
 * 1) 仅允许白名单演示账号使用服务端平台 API Key，其他账号直接拒绝并引导配置 BYOK；
 * 2) 使用平台 Key 的真实调用按客户端 IP 累计每日消费，超过上限拒绝。
 * 业务入口通过 ModelCallContext 写入用户；同步 HTTP 入口可回退到安全上下文。
 */
public class PlatformModelGuardClient implements ModelClient {

    private final ModelClient delegate;
    private final PlatformModelAccessService accessService;
    private final PlatformIpQuotaService quotaService;
    private final ModelProperties properties;

    public PlatformModelGuardClient(ModelClient delegate, PlatformModelAccessService accessService,
                                    PlatformIpQuotaService quotaService, ModelProperties properties) {
        this.delegate = delegate;
        this.accessService = accessService;
        this.quotaService = quotaService;
        this.properties = properties;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        Long userId = currentUserId();
        accessService.requireAllowed(userId);
        quotaService.requireWithinQuota("LLM");
        String answer = delegate.complete(systemPrompt, userPrompt);
        quotaService.recordLlmCost(properties.getChatModel(),
                length(systemPrompt) + length(userPrompt), length(answer));
        return answer;
    }

    private Long currentUserId() {
        ModelCallContext.State context = ModelCallContext.current();
        if (context != null && context.userId() != null) {
            return context.userId();
        }
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
                return principal.userId();
            }
        } catch (RuntimeException ignored) {
            // 安全上下文不可用时按未授权处理
        }
        return null;
    }

    private int length(String text) {
        return text == null ? 0 : text.length();
    }
}
