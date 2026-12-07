package com.researchos.literature;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 文献引用格式化：支持 GB/T 7714、APA、IEEE 三种格式。
 * 作者姓名按录入顺序原样输出（不擅自拆分姓名顺序），避免中英文姓名被错误缩写。
 */
@Component
public class PaperCitationFormatter {

    private static final String STYLE_GB = "GB_T_7714";
    private static final String STYLE_APA = "APA";
    private static final String STYLE_IEEE = "IEEE";
    /** GB/T 7714 超过 3 位作者时只列前 3 位并加“等” */
    private static final int GB_MAX_AUTHORS = 3;

    public String format(Paper paper, String style) {
        String normalized = normalizeStyle(style);
        List<String> authors = parseAuthors(paper.getAuthors());
        String title = blankToNull(paper.getTitle()) == null ? "无题" : paper.getTitle().trim();
        String journal = blankToNull(paper.getJournal());
        Integer year = paper.getPublicationYear();
        String doi = blankToNull(paper.getDoi());
        return switch (normalized) {
            case STYLE_APA -> formatApa(authors, title, journal, year, doi);
            case STYLE_IEEE -> formatIeee(authors, title, journal, year, doi);
            default -> formatGb(authors, title, journal, year, doi);
        };
    }

    private String formatGb(List<String> authors, String title, String journal, Integer year, String doi) {
        StringBuilder builder = new StringBuilder("[1] ");
        String authorText = gbAuthors(authors);
        if (!authorText.isEmpty()) {
            builder.append(authorText).append(". ");
        }
        builder.append(title).append("[J]. ");
        List<String> tail = new ArrayList<>();
        if (journal != null) {
            tail.add(journal);
        }
        if (year != null) {
            tail.add(String.valueOf(year));
        }
        if (!tail.isEmpty()) {
            builder.append(String.join(", ", tail)).append('.');
        }
        if (doi != null) {
            builder.append(" DOI: ").append(doi).append('.');
        }
        return builder.toString().trim();
    }

    private String formatApa(List<String> authors, String title, String journal, Integer year, String doi) {
        StringBuilder builder = new StringBuilder();
        String authorText = apaAuthors(authors);
        if (!authorText.isEmpty()) {
            builder.append(authorText).append(' ');
        }
        builder.append('(').append(year == null ? "n.d." : String.valueOf(year)).append("). ");
        builder.append(title).append('.');
        if (journal != null) {
            builder.append(' ').append(journal).append('.');
        }
        if (doi != null) {
            builder.append(" https://doi.org/").append(doi);
        }
        return builder.toString().trim();
    }

    private String formatIeee(List<String> authors, String title, String journal, Integer year, String doi) {
        StringBuilder builder = new StringBuilder("[1] ");
        String authorText = ieeeAuthors(authors);
        if (!authorText.isEmpty()) {
            builder.append(authorText).append(' ');
        }
        builder.append('"').append(title).append(",\" ");
        if (journal != null) {
            builder.append(journal).append(", ");
        }
        if (year != null) {
            builder.append(year).append('.');
        }
        if (doi != null) {
            builder.append(" doi: ").append(doi).append('.');
        }
        return builder.toString().trim();
    }

    private String gbAuthors(List<String> authors) {
        if (authors.isEmpty()) {
            return "";
        }
        if (authors.size() > GB_MAX_AUTHORS) {
            return String.join(", ", authors.subList(0, GB_MAX_AUTHORS)) + ", 等";
        }
        return String.join(", ", authors);
    }

    private String apaAuthors(List<String> authors) {
        if (authors.isEmpty()) {
            return "";
        }
        if (authors.size() == 1) {
            return authors.get(0) + ".";
        }
        String head = String.join(", ", authors.subList(0, authors.size() - 1));
        return head + ", & " + authors.get(authors.size() - 1) + ".";
    }

    private String ieeeAuthors(List<String> authors) {
        if (authors.isEmpty()) {
            return "";
        }
        if (authors.size() == 1) {
            return authors.get(0) + ",";
        }
        if (authors.size() == 2) {
            return authors.get(0) + " and " + authors.get(1) + ",";
        }
        String head = String.join(", ", authors.subList(0, authors.size() - 1));
        return head + ", and " + authors.get(authors.size() - 1) + ",";
    }

    /** 格式归一：兼容 GB/T 7714、gb-t-7714、GB_T_7714 等写法 */
    private String normalizeStyle(String style) {
        if (style == null || style.isBlank()) {
            return STYLE_GB;
        }
        String normalized = style.trim().toUpperCase().replace('/', '_').replace('-', '_').replace(" ", "");
        if (normalized.startsWith("GB") || "GBT7714".equals(normalized)) {
            return STYLE_GB;
        }
        if (STYLE_APA.equals(normalized)) {
            return STYLE_APA;
        }
        if (STYLE_IEEE.equals(normalized)) {
            return STYLE_IEEE;
        }
        throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的引用格式：" + style);
    }

    private List<String> parseAuthors(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String[] values = JsonUtils.fromJson(json, String[].class);
        if (values == null) {
            return List.of();
        }
        return Arrays.stream(values)
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .toList();
    }

    private String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
