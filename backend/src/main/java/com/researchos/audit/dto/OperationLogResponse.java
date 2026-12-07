package com.researchos.audit.dto;

import java.time.LocalDateTime;

/**
 * 审计日志展示项。detail 为 JSON 字符串，前端按需展开。
 */
public record OperationLogResponse(Long id, Long actorId, String action, String targetType,
                                   Long targetId, String detail, String ip, String traceId,
                                   LocalDateTime createdAt) {
}
