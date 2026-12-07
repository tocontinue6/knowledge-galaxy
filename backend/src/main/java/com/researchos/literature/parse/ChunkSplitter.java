package com.researchos.literature.parse;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 结构感知分块：按页切分，页内按段落累积到约 600 字符，
 * 块间保留约 80 字符重叠以维持语义连续。
 * 不在页间重叠，保证每个分块的 pageNumber 精确可用于引用跳转。
 */
@Component
public class ChunkSplitter {

    private static final int TARGET_CHARS = 600;
    private static final int MIN_CHARS = 40;
    private static final int OVERLAP_CHARS = 80;
    private static final double TOKEN_RATIO = 0.6;

    private final SectionDetector sectionDetector;

    public ChunkSplitter(SectionDetector sectionDetector) {
        this.sectionDetector = sectionDetector;
    }

    public List<ChunkDraft> split(List<String> pageTexts) {
        List<ChunkDraft> drafts = new ArrayList<>();
        String currentSection = null;
        int index = 0;

        for (int page = 1; page <= pageTexts.size(); page++) {
            String pageText = pageTexts.get(page - 1);
            if (pageText == null || pageText.isBlank()) {
                continue;
            }
            StringBuilder buffer = new StringBuilder();
            String pendingSection = currentSection;

            for (String rawLine : pageText.split("\n")) {
                String line = rawLine.trim();
                if (line.isEmpty()) {
                    continue;
                }
                if (sectionDetector.isHeading(line)) {
                    if (buffer.length() >= MIN_CHARS) {
                        index = flush(drafts, buffer, pendingSection, page, index);
                    } else {
                        buffer.setLength(0);
                    }
                    pendingSection = line;
                    continue;
                }
                buffer.append(line).append('\n');
                if (buffer.length() >= TARGET_CHARS) {
                    index = flush(drafts, buffer, pendingSection, page, index);
                }
            }
            if (buffer.length() >= MIN_CHARS) {
                index = flush(drafts, buffer, pendingSection, page, index);
            }
            currentSection = pendingSection;
        }
        return drafts;
    }

    private int flush(List<ChunkDraft> drafts, StringBuilder buffer, String section, int page, int index) {
        String text = buffer.toString().trim();
        if (text.length() < MIN_CHARS) {
            buffer.setLength(0);
            return index;
        }
        drafts.add(new ChunkDraft(index, page, section, text, estimateTokens(text)));
        index++;
        String tail = text.length() > OVERLAP_CHARS ? text.substring(text.length() - OVERLAP_CHARS) : "";
        buffer.setLength(0);
        if (!tail.isEmpty()) {
            buffer.append(tail).append('\n');
        }
        return index;
    }

    private int estimateTokens(String text) {
        return (int) Math.ceil(text.length() * TOKEN_RATIO);
    }

    /**
     * 分块草稿，落库前不持有实体。
     */
    public record ChunkDraft(int index, int pageNumber, String sectionTitle, String text, int tokenCount) {
    }
}
