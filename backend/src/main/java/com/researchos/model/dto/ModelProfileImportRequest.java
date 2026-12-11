package com.researchos.model.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量导入模型档案。逐行校验并返回失败行，成功的行独立落库。
 */
public record ModelProfileImportRequest(
        @NotNull(message = "导入内容不能为空")
        @Size(max = 200, message = "单次最多导入 200 条")
        List<ModelProfileImportItem> items
) {
}
