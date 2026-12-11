package com.researchos.observability.dto;

/**
 * 错误码 Top 统计。
 */
public record ModelCallErrorStat(
        Integer errorCode,
        long calls
) {
}
