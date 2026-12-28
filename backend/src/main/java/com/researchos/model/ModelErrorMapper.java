package com.researchos.model;

import com.researchos.common.result.ResultCode;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模型调用错误映射：把供应商 HTTP 状态与底层异常转成用户可读文案 + 排查建议。
 * 只做展示层映射，不改变原始计费与重试策略。
 */
public final class ModelErrorMapper {

    private static final Pattern HTTP_STATUS = Pattern.compile("HTTP\\s+(\\d{3})");
    private static final int MAX_DETAIL = 160;

    private ModelErrorMapper() {
    }

    public record MappedError(ResultCode code, String message, String suggestion,
                              boolean retryable) {
    }

    public static MappedError map(Throwable ex, ResultCode fallbackCode) {
        String raw = collectMessage(ex);
        String lower = raw.toLowerCase();
        Integer status = httpStatus(raw);

        if (fallbackCode == ResultCode.MODEL_PROFILE_UNAVAILABLE) {
            String message = raw.isBlank() ? "模型档案不可用" : raw;
            return new MappedError(ResultCode.MODEL_PROFILE_UNAVAILABLE, message,
                    "请在 AI 设置中配置并启用你自己的模型 API Key", false);
        }
        if (lower.contains("平台 api 额度") || lower.contains("今日平台 api 额度")) {
            return new MappedError(ResultCode.QUOTA_EXCEEDED, raw.isBlank() ? "当前 IP 今日平台 API 额度已用尽" : raw,
                    "请明日再试，或配置你自己的模型 API Key", false);
        }
        if (fallbackCode == ResultCode.QUOTA_EXCEEDED || lower.contains("额度不足")) {
            return new MappedError(ResultCode.QUOTA_EXCEEDED, "平台 AI 额度不足",
                    "请充值，或切换到 BYOK 模型后重试", false);
        }
        if (status != null && (status == 401 || status == 403)) {
            return new MappedError(ResultCode.MODEL_CALL_FAILED, "密钥无效或无权限",
                    "请检查 API Key 是否正确，或切换到平台模型", false);
        }
        if (status != null && status == 429) {
            return new MappedError(ResultCode.RATE_LIMITED, "模型供应商触发限流",
                    "请稍后重试，或切换其他模型", false);
        }
        if (status != null && status == 404) {
            return new MappedError(ResultCode.MODEL_CALL_FAILED, "模型不存在或请求地址错误",
                    "请核对模型 ID 与 BaseURL 是否匹配", false);
        }
        if (lower.contains("context_length") || lower.contains("maximum context")
                || lower.contains("too many tokens") || lower.contains("上下文")) {
            return new MappedError(ResultCode.MODEL_CALL_FAILED, "输入超过模型上下文限制",
                    "请缩短输入，或切换长上下文模型", false);
        }
        if (isTimeout(lower)) {
            return new MappedError(ResultCode.MODEL_CALL_FAILED, "模型响应超时",
                    "请重试，或切换更快的模型", true);
        }
        if (status != null && status >= 500) {
            return new MappedError(ResultCode.MODEL_CALL_FAILED, "模型服务暂时不可用",
                    "请稍后重试，或切换其他模型", true);
        }
        if (isNetwork(lower)) {
            return new MappedError(ResultCode.MODEL_CALL_FAILED, "无法连接模型服务",
                    "请检查网络与 BaseURL 后重试", true);
        }
        String detail = truncate(raw);
        String message = detail.isBlank() ? "模型调用失败" : "模型调用失败：" + detail;
        return new MappedError(fallbackCode == null ? ResultCode.MODEL_CALL_FAILED : fallbackCode,
                message, "请稍后重试，或切换其他模型", false);
    }

    private static String collectMessage(Throwable ex) {
        StringBuilder builder = new StringBuilder();
        Throwable current = ex;
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                if (builder.length() > 0) {
                    builder.append(" | ");
                }
                builder.append(current.getMessage());
            }
            current = current.getCause();
        }
        return builder.toString();
    }

    private static Integer httpStatus(String message) {
        Matcher matcher = HTTP_STATUS.matcher(message == null ? "" : message);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private static boolean isTimeout(String lower) {
        return lower.contains("timeout") || lower.contains("timed out");
    }

    private static boolean isNetwork(String lower) {
        return lower.contains("connect") || lower.contains("unknownhost")
                || lower.contains("connection reset") || lower.contains("broken pipe")
                || lower.contains("closedchannel");
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replaceAll("(?i)Bearer\\s+\\S+", "Bearer ***");
        return text.length() > MAX_DETAIL ? text.substring(0, MAX_DETAIL) : text;
    }
}
