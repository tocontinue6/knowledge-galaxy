package com.researchos.literature.parse;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.file.StoredFile;
import com.researchos.file.storage.StorageService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperPage;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.task.TaskService;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DOCX 解析流水线：按段落抽取文本与标题层级，构建标题路径（如「2 方法 > 2.1 数据」）。
 * 不做分页、表格、批注与修订追踪；落库时固定 1 页，段落序号写入 chunk 供选区与引用定位。
 */
@Component
public class DocxParsePipeline {

    private static final Logger log = LoggerFactory.getLogger(DocxParsePipeline.class);
    private static final int MAX_PARAGRAPH_CHARS = 4000;
    private static final int MAX_ABSTRACT_CHARS = 1000;
    private static final int MAX_PAGE_CHARS = 200000;
    private static final int MAX_HEADING_LEVEL = 9;
    private static final Pattern HEADING_STYLE =
            Pattern.compile("^(?:heading|标题)\\s*([1-9])$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER_STYLE = Pattern.compile("^([1-9])$");

    private final StorageService storageService;
    private final PaperMapper paperMapper;
    private final PaperPageMapper paperPageMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final TaskService taskService;
    private final PaperIngestSupport ingestSupport;

    public DocxParsePipeline(StorageService storageService, PaperMapper paperMapper,
                             PaperPageMapper paperPageMapper, PaperChunkMapper paperChunkMapper,
                             TaskService taskService, PaperIngestSupport ingestSupport) {
        this.storageService = storageService;
        this.paperMapper = paperMapper;
        this.paperPageMapper = paperPageMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.taskService = taskService;
        this.ingestSupport = ingestSupport;
    }

    /**
     * 执行解析。返回页数（DOCX 固定 1）；失败时把 paper 标记为 FAILED 并抛出业务异常。
     */
    public int parse(StoredFile file, Long userId) {
        Paper paper = ingestSupport.upsertPaper(file, userId);
        try {
            Path path = storageService.resolve(file.getStorageKey());
            List<DocxParagraph> paragraphs = new ArrayList<>();
            String coreTitle;
            String coreAuthor;
            try (InputStream input = Files.newInputStream(path);
                 XWPFDocument document = new XWPFDocument(input)) {
                coreTitle = coreProperty(document, "title");
                coreAuthor = coreProperty(document, "creator");
                paragraphs.addAll(extractParagraphs(document));
            }
            if (paragraphs.isEmpty()) {
                throw new BusinessException(ResultCode.FILE_PROCESS_FAILED,
                        "该 DOCX 没有可提取的段落文本");
            }
            String fullText = joinText(paragraphs);
            persistPage(paper.getId(), fullText);
            int chunkCount = persistChunks(paper.getId(), paragraphs);

            Paper patch = new Paper();
            patch.setId(paper.getId());
            patch.setTitle(resolveTitle(coreTitle, paragraphs, file.getFileName()));
            patch.setAuthors(JsonUtils.toJson(coreAuthor == null ? List.of() : List.of(coreAuthor)));
            patch.setAbstractText(truncate(abstractOf(paragraphs), MAX_ABSTRACT_CHARS));
            patch.setLanguage(detectLanguage(fullText));
            patch.setMetadataSource("DOCX");
            patch.setParseStatus("COMPLETED");
            patch.setPageCount(1);
            patch.setChunkCount(chunkCount);
            paperMapper.updateById(patch);

            ingestSupport.ensureProjectLink(file, paper.getId(), userId);
            taskService.createEmbeddingTask(userId, file.getProjectId(), paper.getId());
            log.info("DOCX 解析完成 paperId={} paragraphs={}", paper.getId(), chunkCount);
            return 1;
        } catch (BusinessException ex) {
            ingestSupport.markFailed(paper.getId());
            throw ex;
        } catch (Exception ex) {
            log.warn("DOCX 解析失败 paperId={} cause={}", paper.getId(), ex.getMessage());
            ingestSupport.markFailed(paper.getId());
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED,
                    "DOCX 解析失败：" + ex.getMessage());
        }
    }

    /**
     * 段落抽取：标题按层级入栈生成标题路径，正文段落继承当前路径。
     * 包级可见，便于单元测试直接验证标题路径与段落序号。
     */
    static List<DocxParagraph> extractParagraphs(XWPFDocument document) {
        List<DocxParagraph> result = new ArrayList<>();
        String[] headingStack = new String[MAX_HEADING_LEVEL];
        int index = 0;
        for (XWPFParagraph paragraph : document.getParagraphs()) {
            String text = normalize(paragraph.getText());
            if (text.isEmpty()) {
                continue;
            }
            index++;
            int level = headingLevel(paragraph);
            if (level > 0) {
                headingStack[level - 1] = truncate(text, 120);
                for (int deeper = level; deeper < MAX_HEADING_LEVEL; deeper++) {
                    headingStack[deeper] = null;
                }
            }
            result.add(new DocxParagraph(index, text, headingPath(headingStack), level > 0));
        }
        return result;
    }

    /** 标题识别：优先样式名（Heading1 / 标题 1），其次 outlineLvl */
    static int headingLevel(XWPFParagraph paragraph) {
        String style = paragraph.getStyle();
        if (style != null) {
            String trimmed = style.trim();
            Matcher matcher = HEADING_STYLE.matcher(trimmed);
            if (matcher.matches()) {
                return Integer.parseInt(matcher.group(1));
            }
            Matcher numeric = NUMBER_STYLE.matcher(trimmed);
            if (numeric.matches()) {
                return Integer.parseInt(numeric.group(1));
            }
        }
        CTPPr properties = paragraph.getCTP().getPPr();
        if (properties != null && properties.isSetOutlineLvl()
                && properties.getOutlineLvl().getVal() != null) {
            int outline = properties.getOutlineLvl().getVal().intValue();
            if (outline >= 0 && outline < MAX_HEADING_LEVEL) {
                return outline + 1;
            }
        }
        return 0;
    }

    private static String headingPath(String[] stack) {
        StringBuilder path = new StringBuilder();
        for (String item : stack) {
            if (item == null) {
                continue;
            }
            if (path.length() > 0) {
                path.append(" > ");
            }
            path.append(item);
        }
        return path.length() == 0 ? null : path.toString();
    }

    private void persistPage(Long paperId, String fullText) {
        paperPageMapper.softDeleteByPaper(paperId);
        PaperPage page = new PaperPage();
        page.setPaperId(paperId);
        page.setPageNumber(1);
        page.setPageText(truncate(fullText, MAX_PAGE_CHARS));
        page.setCharCount(fullText.length());
        paperPageMapper.insert(page);
    }

    private int persistChunks(Long paperId, List<DocxParagraph> paragraphs) {
        paperChunkMapper.softDeleteByPaper(paperId);
        for (DocxParagraph paragraph : paragraphs) {
            PaperChunk chunk = new PaperChunk();
            chunk.setPaperId(paperId);
            chunk.setChunkIndex(paragraph.index());
            chunk.setPageNumber(1);
            chunk.setSectionTitle(paragraph.headingPath());
            chunk.setHeadingPath(paragraph.headingPath());
            chunk.setParagraphIndex(paragraph.index());
            chunk.setChunkText(truncate(paragraph.text(), MAX_PARAGRAPH_CHARS));
            chunk.setTokenCount((int) Math.ceil(paragraph.text().length() / 1.6));
            paperChunkMapper.insert(chunk);
        }
        return paragraphs.size();
    }

    private String resolveTitle(String coreTitle, List<DocxParagraph> paragraphs, String fileName) {
        if (coreTitle != null && !coreTitle.isBlank()) {
            return coreTitle.trim();
        }
        return paragraphs.stream().filter(DocxParagraph::heading).map(DocxParagraph::text)
                .findFirst().map(text -> truncate(text, 200))
                .orElseGet(() -> ingestSupport.stripExtension(fileName));
    }

    private String abstractOf(List<DocxParagraph> paragraphs) {
        return paragraphs.stream().filter(item -> !item.heading()).map(DocxParagraph::text)
                .filter(text -> text.length() >= 20).findFirst().orElse(null);
    }

    private String detectLanguage(String text) {
        long cjk = text.codePoints()
                .filter(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN).count();
        long total = text.codePoints().filter(Character::isLetter).count();
        return total > 0 && (double) cjk / total > 0.3 ? "zh" : "en";
    }

    private String joinText(List<DocxParagraph> paragraphs) {
        StringBuilder text = new StringBuilder();
        for (DocxParagraph paragraph : paragraphs) {
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(paragraph.text());
            if (text.length() >= MAX_PAGE_CHARS) {
                break;
            }
        }
        return text.toString();
    }

    /** 核心属性读取：不同 POI 版本入口不同，读不到时返回 null，不影响解析 */
    private String coreProperty(XWPFDocument document, String name) {
        try {
            var core = document.getProperties().getCoreProperties();
            String value = "title".equals(name) ? core.getTitle() : core.getCreator();
            return value == null || value.isBlank() ? null : value.trim();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\u00A0', ' ').replaceAll("[ \\t]+", " ").trim();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    /** 段落抽取结果：index 从 1 开始，heading 标记是否为标题 */
    record DocxParagraph(int index, String text, String headingPath, boolean heading) {
    }
}
