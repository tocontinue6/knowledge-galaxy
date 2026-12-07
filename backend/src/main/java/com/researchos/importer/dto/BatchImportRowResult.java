package com.researchos.importer.dto;

/**
 * 单行导入结果：SUCCESS 成功、DUPLICATE 重复、INVALID 校验失败。
 */
public record BatchImportRowResult(
        int rowNumber,
        String status,
        String message,
        Long targetId
) {
}
