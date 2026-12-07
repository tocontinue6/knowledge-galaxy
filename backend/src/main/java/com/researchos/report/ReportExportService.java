package com.researchos.report;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.export.dto.ExportFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 报告导出：Markdown 直接输出；DOCX 用 OOXML 最小包结构（不引入额外依赖）；
 * PDF 使用 PDFBox + 系统中文字体嵌入，服务端缺字体时明确报错而不是输出乱码。
 */
@Service
public class ReportExportService {

    private static final float PDF_MARGIN = 56f;
    private static final float PDF_MAX_WIDTH = PDRectangle.A4.getWidth() - PDF_MARGIN * 2;
    private static final float PDF_BODY_FONT_SIZE = 11f;

    /** 中文字体候选：按平台常见路径依次尝试，只接受 TTF（TTC 无法直接嵌入） */
    private static final String[] FONT_CANDIDATES = {
            "C:/Windows/Fonts/simhei.ttf",
            "C:/Windows/Fonts/Deng.ttf",
            "/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttf",
            "/usr/share/fonts/truetype/arphic/uming.ttc",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttf"
    };

    public ExportFile export(AnalysisReport report, String format) {
        String normalized = format == null ? "markdown" : format.trim().toLowerCase();
        String baseName = "report-" + report.getId() + "-v"
                + (report.getVersion() == null ? 1 : report.getVersion());
        return switch (normalized) {
            case "markdown", "md" -> new ExportFile(baseName + ".md", "text/markdown",
                    ReportContentRenderer.toMarkdown(report).getBytes(StandardCharsets.UTF_8));
            case "docx", "word" -> new ExportFile(baseName + ".docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    toDocx(report));
            case "pdf" -> new ExportFile(baseName + ".pdf", "application/pdf", toPdf(report));
            default -> throw new BusinessException(ResultCode.PARAM_INVALID,
                    "不支持的导出格式：" + format + "（可选 markdown / docx / pdf）");
        };
    }

    // ------------------------------------------------------------------ DOCX

    private byte[] toDocx(AnalysisReport report) {
        String markdown = ReportContentRenderer.toMarkdown(report);
        StringBuilder body = new StringBuilder();
        for (String line : markdown.split("\n", -1)) {
            body.append(toParagraph(line));
        }
        String document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:body>" + body
                + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/>"
                + "</w:sectPr></w:body></w:document>";
        String contentTypes = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/word/document.xml\" "
                + "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                + "</Types>";
        String relationships = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" "
                + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" "
                + "Target=\"word/document.xml\"/></Relationships>";

        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            writeEntry(zip, "[Content_Types].xml", contentTypes);
            writeEntry(zip, "_rels/.rels", relationships);
            writeEntry(zip, "word/document.xml", document);
            zip.finish();
            return out.toByteArray();
        } catch (IOException ex) {
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "Word 报告生成失败：" + ex.getMessage());
        }
    }

    private String toParagraph(String line) {
        String text = line == null ? "" : line;
        int headingLevel = 0;
        boolean bold = false;
        boolean bullet = false;
        int fontSize = 21;
        if (text.startsWith("# ")) {
            headingLevel = 1;
            text = text.substring(2);
        } else if (text.startsWith("## ")) {
            headingLevel = 2;
            text = text.substring(3);
        } else if (text.startsWith("### ")) {
            headingLevel = 3;
            text = text.substring(4);
        } else if (text.startsWith("#### ")) {
            headingLevel = 4;
            text = text.substring(5);
        } else if (text.startsWith("**") && text.endsWith("**") && text.length() > 4) {
            bold = true;
            text = text.substring(2, text.length() - 2);
        } else if (text.startsWith("- ")) {
            bullet = true;
            text = "• " + text.substring(2);
        }
        if (headingLevel > 0) {
            bold = true;
            fontSize = switch (headingLevel) {
                case 1 -> 36;
                case 2 -> 30;
                case 3 -> 26;
                default -> 23;
            };
        } else if (bold) {
            fontSize = 23;
        }
        if (text.isBlank()) {
            return "<w:p/>";
        }
        String runProps = "<w:rPr>" + (bold ? "<w:b/>" : "") + "<w:sz w:val=\"" + fontSize + "\"/></w:rPr>";
        String paragraphProps = "<w:pPr><w:spacing w:after=\"120\"/>"
                + (bullet ? "<w:ind w:left=\"360\"/>" : "")
                + "<w:rPr>" + (bold ? "<w:b/>" : "") + "<w:sz w:val=\"" + fontSize + "\"/></w:rPr></w:pPr>";
        return "<w:p>" + paragraphProps + "<w:r>" + runProps
                + "<w:t xml:space=\"preserve\">" + escapeXml(text) + "</w:t></w:r></w:p>";
    }

    private void writeEntry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String escapeXml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    // ------------------------------------------------------------------- PDF

    private byte[] toPdf(AnalysisReport report) {
        String markdown = ReportContentRenderer.toMarkdown(report);
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType0Font font = loadChineseFont(document);
            PdfWriter writer = new PdfWriter(document, font);
            for (String line : markdown.split("\n", -1)) {
                writer.write(plainLine(line), fontSizeFor(line));
            }
            writer.close();
            document.save(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "PDF 报告生成失败：" + ex.getMessage());
        }
    }

    /** 去掉 Markdown 标记，仅保留可阅读文本 */
    private String plainLine(String line) {
        String text = line == null ? "" : line;
        if (text.startsWith("#")) {
            int index = 0;
            while (index < text.length() && text.charAt(index) == '#') {
                index++;
            }
            text = text.substring(index).trim();
        }
        if (text.startsWith("- ")) {
            text = "• " + text.substring(2);
        }
        if (text.startsWith("**") && text.endsWith("**") && text.length() > 4) {
            text = text.substring(2, text.length() - 2);
        }
        return text;
    }

    private float fontSizeFor(String line) {
        if (line == null) {
            return PDF_BODY_FONT_SIZE;
        }
        if (line.startsWith("# ")) {
            return 20f;
        }
        if (line.startsWith("## ")) {
            return 16f;
        }
        if (line.startsWith("### ")) {
            return 13.5f;
        }
        if (line.startsWith("#### ")) {
            return 12f;
        }
        return PDF_BODY_FONT_SIZE;
    }

    private PDType0Font loadChineseFont(PDDocument document) {
        for (String candidate : FONT_CANDIDATES) {
            File file = new File(candidate);
            if (!file.isFile()) {
                continue;
            }
            try {
                return PDType0Font.load(document, file);
            } catch (IOException | IllegalArgumentException ignored) {
                // 尝试下一个候选字体
            }
        }
        throw new BusinessException(ResultCode.FILE_PROCESS_FAILED,
                "服务端缺少可嵌入的中文字体，暂无法导出 PDF，请改用 Markdown 或 Word 导出");
    }

    /** PDF 写入器：负责自动分页与按宽度换行 */
    private static final class PdfWriter {

        private final PDDocument document;
        private final PDType0Font font;
        private PDPageContentStream stream;
        private float cursorY;

        private PdfWriter(PDDocument document, PDType0Font font) throws IOException {
            this.document = document;
            this.font = font;
            newPage();
        }

        private void newPage() throws IOException {
            closeStream();
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            cursorY = PDRectangle.A4.getHeight() - PDF_MARGIN;
        }

        private void write(String text, float fontSize) throws IOException {
            String filtered = filter(text);
            if (filtered.isBlank()) {
                cursorY -= fontSize * 0.8f;
                return;
            }
            for (String segment : wrap(filtered, fontSize)) {
                if (cursorY < PDF_MARGIN) {
                    newPage();
                }
                stream.beginText();
                stream.setFont(font, fontSize);
                stream.newLineAtOffset(PDF_MARGIN, cursorY);
                stream.showText(segment);
                stream.endText();
                cursorY -= fontSize + 5;
            }
        }

        /** 过滤字体不支持的字符（如 emoji、BMP 外字符），避免 showText 抛异常导致整份导出失败 */
        private String filter(String text) throws IOException {
            StringBuilder builder = new StringBuilder();
            int index = 0;
            while (index < text.length()) {
                int codePoint = text.codePointAt(index);
                index += Character.charCount(codePoint);
                if (codePoint > 0xFFFF || Character.isISOControl(codePoint)) {
                    continue;
                }
                String candidate = new String(Character.toChars(codePoint))
                        .replace('\t', ' ');
                try {
                    font.getStringWidth(candidate);
                    builder.append(candidate);
                } catch (IllegalArgumentException ignored) {
                    // 字体缺少字形，跳过该字符
                }
            }
            return builder.toString();
        }

        private List<String> wrap(String text, float fontSize) throws IOException {
            List<String> lines = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            for (int index = 0; index < text.length(); index++) {
                char ch = text.charAt(index);
                String candidate = current.toString() + ch;
                float width = font.getStringWidth(candidate) / 1000 * fontSize;
                if (width > PDF_MAX_WIDTH && current.length() > 0) {
                    lines.add(current.toString());
                    current = new StringBuilder().append(ch);
                } else {
                    current.append(ch);
                }
            }
            if (current.length() > 0) {
                lines.add(current.toString());
            }
            return lines;
        }

        private void close() throws IOException {
            closeStream();
        }

        private void closeStream() throws IOException {
            if (stream != null) {
                stream.close();
                stream = null;
            }
        }
    }
}
