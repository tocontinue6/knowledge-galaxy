package com.researchos.common.util;

/**
 * 当前线程客户端 IP 上下文：HTTP 请求由过滤器写入，异步任务/Agent 运行由任务与运行记录中的 client_ip 恢复。
 * 用于平台 API Key 按 IP 统计每日额度；请求结束或任务执行完成后必须清理，避免线程复用串号。
 */
public final class ClientIpContext {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private ClientIpContext() {
    }

    public static void set(String ip) {
        if (ip == null || ip.isBlank()) {
            HOLDER.remove();
            return;
        }
        String trimmed = ip.trim();
        HOLDER.set(trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed);
    }

    public static String current() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
