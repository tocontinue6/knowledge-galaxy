package com.researchos.reference.download;

import com.researchos.reference.ReferencePaper;

import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * 引用论文 PDF 存储路径与文件名规则（§2.9）：
 * 项目文件夹/核心论文标题/关联文献/引用论文标题.pdf
 * 清理非法字符、限制长度、处理重名与保留名，不生成空文件或越界路径。
 */
final class ReferenceDownloadPaths {

    static final String RELATED_FOLDER = "关联文献";

    private static final Pattern ILLEGAL_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Set<String> WINDOWS_RESERVED = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");
    private static final int MAX_FOLDER_LENGTH = 80;
    private static final int MAX_FILE_BASE_LENGTH = 100;

    private ReferenceDownloadPaths() {
    }

    static String coreFolderName(String paperTitle, Long corePaperId) {
        String fallback = "核心论文-" + (corePaperId == null ? "未命名" : corePaperId);
        return sanitize(paperTitle, fallback, MAX_FOLDER_LENGTH);
    }

    /** 核心论文 PDF 文件名：与核心论文文件夹同名（核心论文A/核心论文A.pdf） */
    static String corePaperFileName(String paperTitle, Long corePaperId) {
        return coreFolderName(paperTitle, corePaperId) + ".pdf";
    }

    /** 核心论文原始 PDF 放在核心论文文件夹根目录，重名时追加序号 */
    static String corePaperStorageKey(Long projectId, String coreFolder, String baseFileName, int suffix) {
        String fileName = baseFileName;
        if (suffix > 1) {
            fileName = stripPdfSuffix(baseFileName) + " (" + suffix + ").pdf";
        }
        return "projects/" + projectId + "/" + coreFolder + "/" + fileName;
    }

    static String referenceFileName(ReferencePaper reference) {
        String raw = reference.getTitle();
        if (raw == null || raw.isBlank()) {
            raw = reference.getDoi();
        }
        if (raw == null || raw.isBlank()) {
            raw = "引用论文-" + (reference.getReferenceIndex() == null ? reference.getId() : reference.getReferenceIndex());
        }
        String base = stripPdfSuffix(raw);
        String sanitized = sanitize(base, "引用论文-" + reference.getId(), MAX_FILE_BASE_LENGTH);
        return sanitized + ".pdf";
    }

    static String uniqueStorageKey(Long projectId, String coreFolder, String baseFileName,
                                   Predicate<String> exists) {
        String folder = "projects/" + projectId + "/" + coreFolder + "/" + RELATED_FOLDER + "/";
        String fileName = baseFileName;
        String storageKey = folder + fileName;
        int suffix = 2;
        while (exists.test(storageKey) && suffix <= 200) {
            String base = stripPdfSuffix(baseFileName);
            fileName = base + " (" + suffix + ").pdf";
            storageKey = folder + fileName;
            suffix++;
        }
        return storageKey;
    }

    static String sanitize(String raw, String fallback, int maxLength) {
        String value = raw == null ? "" : raw.trim();
        value = stripPdfSuffixIfNeeded(value);
        value = ILLEGAL_CHARS.matcher(value).replaceAll("_");
        value = WHITESPACE.matcher(value).replaceAll(" ").trim();
        value = value.replaceAll("^\\.+", "").replaceAll("[. ]+$", "").trim();
        if (value.isEmpty() || ".".equals(value) || "..".equals(value)) {
            value = fallback;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (WINDOWS_RESERVED.contains(upper)) {
            value = "_" + value;
        }
        if (value.length() > maxLength) {
            value = value.substring(0, maxLength).replaceAll("[. ]+$", "").trim();
            if (value.isEmpty()) {
                value = fallback;
            }
        }
        return value;
    }

    private static String stripPdfSuffixIfNeeded(String value) {
        return value.toLowerCase(Locale.ROOT).endsWith(".pdf") ? stripPdfSuffix(value) : value;
    }

    private static String stripPdfSuffix(String value) {
        String trimmed = value.trim();
        if (trimmed.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            return trimmed.substring(0, trimmed.length() - 4).trim();
        }
        return trimmed;
    }
}
