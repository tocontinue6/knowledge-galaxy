package com.researchos.file.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 更新文件夹请求：可改名、移动、调整排序。
 */
public record FolderUpdateRequest(
        @NotBlank(message = "文件夹名称不能为空")
        @Size(max = 128, message = "文件夹名称不能超过 128 字")
        String name,

        Long parentId,
        Integer sortOrder
) {
}
