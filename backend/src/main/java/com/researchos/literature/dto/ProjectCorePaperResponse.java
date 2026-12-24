package com.researchos.literature.dto;

/**
 * 当前研究任务的核心论文角色信息。
 */
public record ProjectCorePaperResponse(
        Long projectId,
        Long paperId,
        String title,
        String parseStatus) {
}
