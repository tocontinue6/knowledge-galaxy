package com.researchos.literature.dto;

import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 文献导入请求：支持 DOI / 链接 / 手工元数据三种入口。
 * title 与 doi 至少填一项；url 仅用于从中解析 DOI，不落库。
 */
public record PaperImportRequest(
        @Size(max = 500, message = "标题不能超过 500 个字符")
        String title,
        @Size(max = 255, message = "DOI 不能超过 255 个字符")
        String doi,
        @Size(max = 1000, message = "链接不能超过 1000 个字符")
        String url,
        @Size(max = 255, message = "期刊名不能超过 255 个字符")
        String journal,
        Integer publicationYear,
        List<String> authors
) {
}
