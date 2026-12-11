package com.researchos.model.dto;

import java.util.List;

/**
 * 导入结果：成功条数与失败行明细。
 */
public record ModelProfileImportResponse(
        int created,
        List<ModelProfileImportFailure> failed
) {
}
