package com.researchos.literature.dto;

/**
 * 知识图谱论文目录选择器中的关联文献条目（核心论文下已解析的引用论文）。
 */
public record PaperDirectoryReferenceItem(
        Long paperId,
        String title,
        String parseStatus) {
}
