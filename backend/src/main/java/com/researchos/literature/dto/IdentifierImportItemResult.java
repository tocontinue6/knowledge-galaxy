package com.researchos.literature.dto;

import java.util.List;

/**
 * 单个标识符导入结果。status：SUCCESS 已导入；DUPLICATE 项目内已存在；FAILED 解析或导入失败。
 */
public record IdentifierImportItemResult(
        String input,
        String identifierType,
        String identifier,
        String status,
        Long paperId,
        String title,
        List<String> authors,
        Integer publicationYear,
        String journal,
        String doi,
        boolean pdfAvailable,
        Long fileId,
        Long duplicatePaperId,
        String duplicateTitle,
        String message
) {
    public static IdentifierImportItemResult failed(String input, String type, String identifier, String message) {
        return new IdentifierImportItemResult(input, type, identifier, "FAILED", null, null, List.of(),
                null, null, null, false, null, null, null, message);
    }

    public static IdentifierImportItemResult duplicate(String input, String type, String identifier,
                                                       Long duplicatePaperId, String duplicateTitle, String message) {
        return new IdentifierImportItemResult(input, type, identifier, "DUPLICATE", null, duplicateTitle,
                List.of(), null, null, null, false, null, duplicatePaperId, duplicateTitle, message);
    }
}
