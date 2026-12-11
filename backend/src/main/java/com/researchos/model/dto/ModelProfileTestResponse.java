package com.researchos.model.dto;

/**
 * 模型档案连通性测试结果：只返回延迟与模型回显，不返回密钥。
 */
public record ModelProfileTestResponse(
        Long id,
        boolean success,
        long latencyMs,
        String modelName,
        String reply,
        /** 本次测试是否顺带关闭了演示模式，前端据此提示"已切换为真实调用" */
        boolean demoModeDisabled
) {
}
