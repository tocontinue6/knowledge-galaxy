package com.researchos.literature.dto;

import java.util.List;

/**
 * 知识图谱论文目录选择器中的核心论文节点，其下挂载“关联文献”引用论文。
 */
public record PaperDirectoryItem(
        Long paperId,
        String title,
        String parseStatus,
        List<PaperDirectoryReferenceItem> references) {
}
