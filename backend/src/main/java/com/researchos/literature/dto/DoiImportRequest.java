package com.researchos.literature.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * DOI 快速导入请求：输入 DOI 或 doi.org 链接，后端检索元数据并尝试下载开放获取 PDF。
 */
public record DoiImportRequest(
        @NotBlank(message = "请输入 DOI")
        @Size(max = 255, message = "DOI 不能超过 255 个字符")
        String doi,
        Long folderId
) {
}
