package com.researchos.literature.dto;

/**
 * 重复文献提示：随 40900 一起返回，前端据此展示已存在的文献并跳转查看。
 */
public record PaperDuplicateResponse(
        Long duplicatePaperId,
        String duplicateTitle
) {
}
