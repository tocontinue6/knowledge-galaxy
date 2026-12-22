package com.researchos.reference.dto;

import java.util.List;

/**
 * 阅读引用论文时展示的引用上下文与摘要（来自核心论文对该引用论文的引用记录）。
 */
public record ReferenceReaderContextResponse(
        Long referenceId,
        Long corePaperId,
        Integer referenceIndex,
        String title,
        String abstractText,
        List<String> citationContexts) {
}
