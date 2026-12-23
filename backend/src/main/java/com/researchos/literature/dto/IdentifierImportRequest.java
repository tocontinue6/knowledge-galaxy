package com.researchos.literature.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 按标识符批量导入文献请求：每项支持 DOI、PMID、arXiv ID、ISBN 或 ADS 条码。
 * folderId 为导入目标文件夹（0 或空表示项目根目录）。
 */
public record IdentifierImportRequest(
        @NotEmpty(message = "请至少输入一个标识符")
        @Size(max = 50, message = "一次最多导入 50 个标识符")
        List<@NotBlank(message = "标识符不能为空") String> identifiers,
        Long folderId
) {
}
