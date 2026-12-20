package com.researchos.literature.parse;

import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 章节标题识别（PDF 文本行启发式）。
 * 同时用于分块章节标签与阅读器目录提取：只认通用章节名与带编号的短标题，
 * 过滤纯数字坐标、作者单位与正文句子等误判。
 */
@Component
public class SectionDetector {

    private static final Set<String> KNOWN_HEADINGS = Set.of(
            "摘要", "abstract", "引言", "introduction", "前言",
            "相关工作", "related work", "背景", "background",
            "方法", "methods", "method", "methodology", "研究方法", "materials and methods",
            "结果", "results", "实验", "experiment", "experiments", "evaluation", "评估",
            "讨论", "discussion", "结论", "conclusion", "conclusions",
            "局限", "limitations", "limitation", "不足",
            "参考文献", "references", "致谢", "acknowledgements", "acknowledgments",
            "acknowledgement", "acknowledgment", "附录", "appendix"
    );

    /** 编号标题：1 / 1. / 1.2 / 3.2.1. 后跟短标题，允许编号末尾带点 */
    private static final Pattern NUMBERED =
            Pattern.compile("^(\\d{1,2}(?:\\.\\d{1,2}){0,3})\\.?\\s+(\\S.*)$");
    /** 罗马数字一级标题：I. Introduction */
    private static final Pattern ROMAN_NUMBERED = Pattern.compile("^([IVX]{1,4})\\.\\s+(\\S.*)$");
    /** 字母二级标题：A. Datasets */
    private static final Pattern LETTER_NUMBERED = Pattern.compile("^([A-H])\\.\\s+(\\S.*)$");
    /** 中文句读：出现在标题中通常是正文句子 */
    private static final Pattern CJK_SENTENCE_MARK = Pattern.compile("[，。；：、！？]");
    /** 作者单位类行：常被误判为编号标题 */
    private static final Pattern AFFILIATION = Pattern.compile(
            "(?i)\\b(university|institute|department|school|college|laboratory|academy|corporation|inc|ltd)\\b");
    /** 邮编等长数字：出现在标题里通常不是章节名 */
    private static final Pattern LONG_NUMBER = Pattern.compile("\\b\\d{4,}\\b");
    private static final int MAX_TITLE_LENGTH = 70;
    private static final int MAX_TITLE_WORDS = 10;

    public boolean isHeading(String line) {
        return headingLevel(line) > 0;
    }

    /**
     * 标题层级：0 表示不是标题；带编号按编号段数（最多 3 级），未编号的通用章节名为 1 级。
     */
    public int headingLevel(String line) {
        if (line == null) {
            return 0;
        }
        String text = line.trim().replaceAll("\\s+", " ");
        if (text.isEmpty() || text.length() > 90) {
            return 0;
        }
        if (isKnownHeading(text)) {
            return 1;
        }
        Matcher matcher = NUMBERED.matcher(text);
        if (matcher.matches()) {
            String number = matcher.group(1);
            if (!isPlausibleTitle(matcher.group(2).trim())) {
                return 0;
            }
            return Math.min(Math.max(number.split("\\.").length, 1), 3);
        }
        matcher = ROMAN_NUMBERED.matcher(text);
        if (matcher.matches() && isPlausibleTitle(matcher.group(2).trim())) {
            return 1;
        }
        matcher = LETTER_NUMBERED.matcher(text);
        if (matcher.matches() && !matcher.group(2).contains(",")
                && isPlausibleTitle(matcher.group(2).trim())) {
            return 2;
        }
        return 0;
    }

    /** 目录展示标题：压缩空白并去掉末尾冒号 */
    public String normalizeHeading(String line) {
        String text = line == null ? "" : line.trim().replaceAll("\\s+", " ");
        return text.replaceAll("[：:]$", "").trim();
    }

    private boolean isKnownHeading(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replaceAll("[：:.]$", "").trim();
        return KNOWN_HEADINGS.contains(lower);
    }

    private boolean isPlausibleTitle(String title) {
        if (title.length() < 2 || title.length() > MAX_TITLE_LENGTH) {
            return false;
        }
        char first = title.charAt(0);
        if (!(Character.isUpperCase(first) || isCjk(first))) {
            return false;
        }
        // 正文句子常以句末标点结尾，标题不会
        if (title.matches(".*[.,;。，；、]$")) {
            return false;
        }
        if (CJK_SENTENCE_MARK.matcher(title).find()) {
            return false;
        }
        if (AFFILIATION.matcher(title).find() || LONG_NUMBER.matcher(title).find()) {
            return false;
        }
        long letters = title.codePoints().filter(Character::isLetter).count();
        long nonSpace = title.codePoints().filter(cp -> !Character.isWhitespace(cp)).count();
        if (letters < 2 || nonSpace == 0 || (double) letters / nonSpace < 0.5) {
            return false;
        }
        return title.split("\\s+").length <= MAX_TITLE_WORDS;
    }

    private boolean isCjk(char ch) {
        return Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN;
    }
}
