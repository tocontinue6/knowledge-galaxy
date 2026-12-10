package com.researchos.model.dto;

/**
 * 模型档案连通性测试结果：只返回延迟与模型回显，不返回密钥。
 */
public record ModelProfileTestResponse(
        Long id,
        boolean success,
        long latencyMs,
        String modelName,
        String reply
) {
}
