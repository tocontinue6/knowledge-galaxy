package com.researchos.file.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 移动文件到指定目录。folderId=0 表示根目录。
 */
public record MoveFileRequest(
        @NotNull(message = "目标目录不能为空")
        Long folderId
) {
}
