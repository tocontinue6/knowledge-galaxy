package com.researchos.model.dto;

import java.util.List;

/**
 * 供应商模型列表：失败时 models 为空，message 给出可读原因，前端仍允许手填模型 ID。
 */
public record ModelProfileModelsResponse(
        List<String> models,
        String message
) {
}
