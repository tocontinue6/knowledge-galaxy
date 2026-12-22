package com.researchos.common.result;

/**
 * 业务错误码。code 走响应体，httpStatus 表达协议层语义，两者一一对应。
 * 与 docs/MVP_PLAN.md §3.2 保持一致，前端只判断 code。
 */
public enum ResultCode {

    OK(200, "success", 200),

    PARAM_INVALID(40000, "请求参数格式错误", 400),
    PARAM_VALIDATION_FAILED(40001, "参数校验失败", 400),
    UNSUPPORTED_DOCUMENT_TYPE(40004, "不支持的文档类型", 400),

    AUTH_REQUIRED(40100, "未登录或登录状态已失效", 401),
    AUTH_INVALID_CREDENTIALS(40101, "邮箱或密码错误", 401),
    AUTH_TOKEN_EXPIRED(40102, "登录已过期，请重新登录", 401),

    FORBIDDEN(40300, "无权访问该资源", 403),
    ACCOUNT_DISABLED(40301, "账号已被禁用", 403),

    NOT_FOUND(40400, "资源不存在", 404),

    STATE_CONFLICT(40900, "当前状态不允许该操作", 409),
    VERSION_CONFLICT(40901, "数据已被修改，请刷新后重试", 409),
    DOCUMENT_ACTION_RUNNING(40902, "同类文档动作正在进行中", 409),
    ZOTERO_IMPORT_RUNNING(40910, "Zotero 导入任务正在进行中", 409),

    BUSINESS_RULE_VIOLATION(42200, "业务规则校验失败", 422),
    BUDGET_CONFIRM_REQUIRED(42210, "预估用量超出阈值，请确认后重试", 422),
    MODEL_PROFILE_UNAVAILABLE(42211, "模型档案不可用", 422),
    QUOTA_EXCEEDED(42212, "AI 额度不足", 422),
    ZOTERO_NOT_CONNECTED(42220, "尚未连接 Zotero 或连接已失效", 422),
    ZOTERO_AUTH_FAILED(42221, "Zotero 授权失败，请重新授权", 422),
    ZOTERO_PERMISSION_DENIED(42222, "Zotero 授权权限不足", 422),
    OAUTH2_AUTH_FAILED(42223, "第三方账号授权失败，请重新授权", 422),

    RATE_LIMITED(42900, "请求过于频繁，请稍后再试", 429),
    ZOTERO_RATE_LIMITED(42910, "Zotero 服务限流，请稍后重试", 429),

    INTERNAL_ERROR(50000, "系统繁忙，请稍后重试", 500),
    MODEL_CALL_FAILED(50001, "模型调用失败", 500),
    FILE_PROCESS_FAILED(50002, "文件处理失败", 500),
    AGENT_RUN_FAILED(50003, "智能体执行失败", 500),
    ZOTERO_API_ERROR(50004, "Zotero 服务暂时不可用", 500);

    private final int code;
    private final String message;
    private final int httpStatus;

    ResultCode(int code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
