package com.researchos.model.dto;

/**
 * 导入失败行：index 为原数组下标，便于前端定位。
 */
public record ModelProfileImportFailure(
        int index,
        String name,
        String reason
) {
}
