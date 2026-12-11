package com.researchos.observability;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelErrorMapper;
import com.researchos.model.ModelProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 模型客户端包装：在原调用前后计时并写入调用日志，任何埋点异常都不影响业务结果。
 * 只记录输入长度与 SHA-256，不落提示词或用户输入全文。
 */
public class InstrumentedModelClient implements ModelClient {

    private final ModelClient delegate;
    private final ModelCallLogService logService;
    private final ModelProperties properties;
    private final Long modelProfileId;

    public InstrumentedModelClient(ModelClient delegate, ModelCallLogService logService,
                                   ModelProperties properties, Long modelProfileId) {
        this.delegate = delegate;
        this.logService = logService;
        this.properties = properties;
        this.modelProfileId = modelProfileId;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        ModelCallContext.State context = ModelCallContext.current();
        int retriesBefore = context == null ? 0 : context.retries();
        int promptChars = length(systemPrompt) + length(userPrompt);
        long startedAt = System.currentTimeMillis();
        try {
            String answer = delegate.complete(systemPrompt, userPrompt);
            record(context, retriesBefore, startedAt, true, null, promptChars,
                    length(answer), systemPrompt, userPrompt);
            return answer;
        } catch (RuntimeException ex) {
            ResultCode fallback = ex instanceof BusinessException business
                    ? business.getResultCode() : ResultCode.MODEL_CALL_FAILED;
            Integer errorCode = ModelErrorMapper.map(ex, fallback).code().getCode();
            record(context, retriesBefore, startedAt, false, errorCode, promptChars, 0,
                    systemPrompt, userPrompt);
            throw ex;
        }
    }

    private void record(ModelCallContext.State context, int retriesBefore, long startedAt,
                        boolean success, Integer errorCode, int promptChars, int completionChars,
                        String systemPrompt, String userPrompt) {
        try {
            int latency = (int) Math.max(0, System.currentTimeMillis() - startedAt);
            int retries = context == null ? 0 : Math.max(0, context.retries() - retriesBefore);
            logService.record(new ModelCallLogService.CallSnapshot(
                    context == null ? securityUserId() : context.userId(),
                    context == null ? null : context.runId(),
                    context == null ? null : context.taskId(),
                    modelProfileId,
                    properties.getProvider(),
                    properties.getChatModel(),
                    context == null ? "UNKNOWN" : context.action(),
                    latency, success, retries, errorCode,
                    promptChars, sha256(systemPrompt, userPrompt), promptChars, completionChars));
        } catch (RuntimeException ignored) {
            // 埋点失败不影响业务
        }
    }

    /** 非 Agent 线程可能没有显式上下文，尽力从安全上下文取当前用户 */
    private Long securityUserId() {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
                return principal.userId();
            }
        } catch (RuntimeException ignored) {
            // 安全上下文不可用时保持空
        }
        return null;
    }

    private int length(String text) {
        return text == null ? 0 : text.length();
    }

    private String sha256(String systemPrompt, String userPrompt) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String joined = (systemPrompt == null ? "" : systemPrompt) + "\n"
                    + (userPrompt == null ? "" : userPrompt);
            byte[] hash = digest.digest(joined.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte value : hash) {
                builder.append(String.format("%02x", value));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            return null;
        }
    }
}
