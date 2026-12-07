package com.researchos.settings.dto;

/**
 * 模型配置只读展示。apiKey 永不返回，只用 configured 表示是否已配置。
 */
public record ModelSettingsResponse(String provider, String chatModel, String embeddingModel,
                                    int embeddingDim, boolean configured, boolean degraded,
                                    String note) {
}
