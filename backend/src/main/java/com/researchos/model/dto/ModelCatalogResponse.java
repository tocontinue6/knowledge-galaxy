package com.researchos.model.dto;

import java.time.LocalDateTime;

/**
 * 平台模型目录响应：价格单位为「微分 / 千 token」，倍率为万分比。
 */
public record ModelCatalogResponse(
        Long id,
        String modelName,
        String displayName,
        String provider,
        String capabilityTags,
        Integer contextLength,
        Long inputPricePer1k,
        Long outputPricePer1k,
        Integer multiplierBp,
        boolean free,
        /** 是否为当前平台默认模型对应的目录条目 */
        boolean current,
        boolean active,
        Integer sortNo,
        String remark,
        LocalDateTime createdAt
) {
}
