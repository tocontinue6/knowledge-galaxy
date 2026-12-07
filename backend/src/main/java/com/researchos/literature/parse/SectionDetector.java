package com.researchos.literature.parse;

import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * 章节标题识别。只做启发式判断，目标是给分块打上可读的章节标签，
 * 不追求与原文目录完全一致。
 */
@Component
public class SectionDetector {

    private static final Set<String> KNOWN_HEADINGS = Set.of(
            "摘要", "abstract", "引言", "introduction", "前言",
            "方法", "methods", "materials and methods", "methodology",
            "结果", "results", "讨论", "discussion",
            "结论", "conclusion", "conclusions",
            "参考文献", "references", "致谢", "acknowledgements", "acknowledgments"
    );

    private static final Pattern NUMBERED = Pattern.compile("^\\d{1,2}(\\.\\d{1,2}){0,2}\\s+\\S.{0,60}$");

    public boolean isHeading(String line) {
        if (line == null) {
            return false;
        }
        String text = line.trim();
        if (text.isEmpty() || text.length() > 80) {
            return false;
        }
        String lower = text.toLowerCase();
        if (KNOWN_HEADINGS.contains(lower)) {
            return true;
        }
        if (KNOWN_HEADINGS.contains(lower.replaceAll("[：:.]$", ""))) {
            return true;
        }
        if (NUMBERED.matcher(text).matches() && !text.endsWith("。") && !text.endsWith(".")) {
            // 避免把 "2023 年数据显示…" 这类正文误判为标题：数字编号后应跟短标题
            return text.split("\\s+").length <= 8;
        }
        return false;
    }
}
