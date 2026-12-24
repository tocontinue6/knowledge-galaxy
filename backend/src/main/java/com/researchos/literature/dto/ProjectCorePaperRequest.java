package com.researchos.literature.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 将项目内任意论文设为当前研究任务核心论文。
 */
public record ProjectCorePaperRequest(@NotNull(message = "论文 ID 不能为空") Long paperId) {
}
