package com.researchos.export;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;

/**
 * 导出格式：扩展名与响应 Content-Type 一一对应，解析失败按参数错误处理。
 */
public enum ExportFormat {

    JSON("json", "application/json; charset=UTF-8"),
    CSV("csv", "text/csv; charset=UTF-8"),
    MARKDOWN("markdown", "text/markdown; charset=UTF-8");

    private final String extension;
    private final String contentType;

    ExportFormat(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    public String getExtension() {
        return extension;
    }

    public String getContentType() {
        return contentType;
    }

    /** 缺省按 json 处理，md 作为 markdown 的别名 */
    public static ExportFormat parse(String value) {
        if (value == null || value.isBlank()) {
            return JSON;
        }
        String normalized = value.trim().toLowerCase();
        if ("md".equals(normalized)) {
            return MARKDOWN;
        }
        for (ExportFormat format : values()) {
            if (format.extension.equals(normalized)) {
                return format;
            }
        }
        throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的导出格式：" + value);
    }
}
