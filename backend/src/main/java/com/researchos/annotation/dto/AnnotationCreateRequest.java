package com.researchos.annotation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 新增批注请求：pageNumber 必填，quote 为选中原文，rects 为页内归一化几何（区域/墨迹可为空）。
 * annotationType 缺省 HIGHLIGHT；color 支持 hex 或历史枚举名；extra 存墨迹路径等扩展信息。
 */
public record AnnotationCreateRequest(
        @NotNull(message = "页码不能为空")
        @Min(value = 1, message = "页码必须从 1 开始")
        Integer pageNumber,
        @Size(max = 4000, message = "引用原文不能超过 4000 个字符")
        String quote,
        @Size(max = 2000, message = "批注内容不能超过 2000 个字符")
        String comment,
        String color,
        String annotationType,
        @Valid
        @Size(max = 2000, message = "高亮矩形数量过多")
        List<NormalizedRect> rects,
        @Size(max = 20, message = "标签数量不能超过 20 个")
        List<String> tags,
        Map<String, Object> extra,
        @Size(max = 500, message = "前文锚点不能超过 500 个字符")
        String prefixText,
        @Size(max = 500, message = "后文锚点不能超过 500 个字符")
        String suffixText,
        @Min(value = 0, message = "文本偏移不能为负数")
        Integer textOffsetStart,
        @Min(value = 0, message = "文本偏移不能为负数")
        Integer textOffsetEnd,
        @Size(max = 128, message = "文件哈希不能超过 128 个字符")
        String pdfFileHash,
        @DecimalMin(value = "0.0", message = "页面宽度不合法")
        @DecimalMax(value = "100000.0", message = "页面宽度不合法")
        BigDecimal pageWidth,
        @DecimalMin(value = "0.0", message = "页面高度不合法")
        @DecimalMax(value = "100000.0", message = "页面高度不合法")
        BigDecimal pageHeight,
        @Size(max = 128, message = "排序键不能超过 128 个字符")
        String annotationSortIndex
) {
}
