package com.researchos.annotation.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

/**
 * 归一化矩形：以页面宽高为 1 的相对坐标，前端按当前缩放换算成像素，
 * 因此同一批注在不同缩放、不同屏幕上位置一致。
 */
public record NormalizedRect(
        @DecimalMin(value = "0.0", message = "x 必须在 0-1 之间")
        @DecimalMax(value = "1.0", message = "x 必须在 0-1 之间")
        Double x,
        @DecimalMin(value = "0.0", message = "y 必须在 0-1 之间")
        @DecimalMax(value = "1.0", message = "y 必须在 0-1 之间")
        Double y,
        @DecimalMin(value = "0.0", message = "width 必须在 0-1 之间")
        @DecimalMax(value = "1.0", message = "width 必须在 0-1 之间")
        Double width,
        @DecimalMin(value = "0.0", message = "height 必须在 0-1 之间")
        @DecimalMax(value = "1.0", message = "height 必须在 0-1 之间")
        Double height
) {
}
