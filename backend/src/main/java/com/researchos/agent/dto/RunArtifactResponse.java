package com.researchos.agent.dto;

/**
 * 运行产物引用：后台文档动作（如全文总结）完成后，运行详情据此回显产物位置。
 * 同步问答运行的 artifact 为空。
 */
public record RunArtifactResponse(
        String type,
        Long id,
        String status,
        Long taskId,
        boolean cached
) {
}
