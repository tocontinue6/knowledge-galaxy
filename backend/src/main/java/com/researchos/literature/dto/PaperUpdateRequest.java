package com.researchos.literature.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 人工修正文献元数据。文献是跨项目共享实体，修改会对所有关联项目生效。
 */
public record PaperUpdateRequest(
        @NotBlank(message = "标题不能为空")
        @Size(max = 500, message = "标题不能超过 500 字")
        String title,

        @Size(max = 50, message = "作者最多 50 个")
        List<@Size(max = 120, message = "单个作者名不超过 120 字") String> authors,

        @Size(max = 100, message = "关键词最多 100 个")
        List<String> keywords,

        Integer publicationYear,
        @Size(max = 255, message = "期刊名不能超过 255 字")
        String journal,
        @Size(max = 128, message = "DOI 不能超过 128 字")
        String doi,
        @Size(max = 20000, message = "摘要不能超过 20000 字")
        String abstractText
) {
}
