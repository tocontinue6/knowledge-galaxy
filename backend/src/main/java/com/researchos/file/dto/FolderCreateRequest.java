package com.researchos.file.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建文件夹请求。
 */
public record FolderCreateRequest(
        @NotBlank(message = "文件夹名称不能为空")
        @Size(max = 128, message = "文件夹名称不能超过 128 字")
        String name,

        Long parentId
) {
}
