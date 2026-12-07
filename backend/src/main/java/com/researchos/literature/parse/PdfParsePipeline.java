package com.researchos.literature.parse;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.file.StoredFile;
import com.researchos.file.storage.StorageService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperPage;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.task.TaskService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PDF 解析流水线：文本抽取 -> 页映射 -> 元数据 -> 章节识别 -> 分块 -> 落库 -> 建立项目关联。
 * 页码语义统一为 PDF 物理页序号（1 起），引用跳转直接复用。
 */
@Component
public class PdfParsePipeline {

    private static final Logger log = LoggerFactory.getLogger(PdfParsePipeline.class);
    private static final int MIN_TEXT_CHARS = 20;
    private static final Pattern DOI_PATTERN = Pattern.compile("10\\.\\d{4,9}/[-._;()/:A-Za-z0-9]+");
    private static final Pattern YEAR_PATTERN = Pattern.compile("(19|20)\\d{2}");

    private final StorageService storageService;
    private final PaperMapper paperMapper;
    private final PaperPageMapper paperPageMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final ChunkSplitter chunkSplitter;
    private final TaskService taskService;

    public PdfParsePipeline(StorageService storageService, PaperMapper paperMapper,
                            PaperPageMapper paperPageMapper, PaperChunkMapper paperChunkMapper,
                            ProjectPaperMapper projectPaperMapper, ChunkSplitter chunkSplitter,
                            TaskService taskService) {
        this.storageService = storageService;
        this.paperMapper = paperMapper;
        this.paperPageMapper = paperPageMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.chunkSplitter = chunkSplitter;
        this.taskService = taskService;
    }

    /**
     * 执行解析。返回总页数；失败时把 paper 标记为 FAILED 并抛出业务异常。
     */
    public int parse(StoredFile file, Long userId) {
        Paper paper = upsertPaper(file, userId);
        try {
            Path path = storageService.resolve(file.getStorageKey());
            List<String> pageTexts = new ArrayList<>();
            int pageCount;

            try (PDDocument document = Loader.loadPDF(path.toFile())) {
                pageCount = document.getNumberOfPages();
                PDFTextStripper stripper = new PDFTextStripper();
                for (int page = 1; page <= pageCount; page++) {
                    stripper.setStartPage(page);
                    stripper.setEndPage(page);
                    pageTexts.add(normalize(stripper.getText(document)));
                }
                int totalChars = pageTexts.stream().mapToInt(String::length).sum();
                if (totalChars < MIN_TEXT_CHARS) {
                    throw new BusinessException(ResultCode.FILE_PROCESS_FAILED,
                            "该 PDF 没有可提取的文本层，需要 OCR（MVP 不支持）");
                }

                Metadata meta = extractMetadata(document, pageTexts, file.getFileName());
                persistPages(paper.getId(), pageTexts);
                int chunkCount = persistChunks(paper.getId(), pageTexts);

                Paper patch = new Paper();
                patch.setId(paper.getId());
                patch.setTitle(meta.title());
                patch.setAuthors(meta.authorsJson());
                patch.setAbstractText(meta.abstractText());
                patch.setKeywords(meta.keywordsJson());
                patch.setPublicationYear(meta.year());
                patch.setDoi(meta.doi());
                patch.setLanguage(meta.language());
                patch.setMetadataSource(meta.source());
                patch.setParseStatus("COMPLETED");
                patch.setPageCount(pageCount);
                patch.setChunkCount(chunkCount);
                paperMapper.updateById(patch);

                ensureProjectLink(file, paper.getId(), userId);
                // 分块完成后自动生成向量，失败不影响解析结果，检索侧可降级为关键词
                taskService.createEmbeddingTask(userId, file.getProjectId(), paper.getId());
                log.info("文献解析完成 paperId={} pages={} chunks={}", paper.getId(), pageCount, chunkCount);
                return pageCount;
            }
        } catch (BusinessException ex) {
            markFailed(paper.getId());
            throw ex;
        } catch (Exception ex) {
            log.warn("文献解析失败 paperId={} cause={}", paper.getId(), ex.getMessage());
            markFailed(paper.getId());
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "PDF 解析失败：" + ex.getMessage());
        }
    }

    private Paper upsertPaper(StoredFile file, Long userId) {
        List<Paper> existing = paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                .eq(Paper::getFileId, file.getId())
                .eq(Paper::getDeleted, 0L)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            Paper paper = existing.get(0);
            Paper patch = new Paper();
            patch.setId(paper.getId());
            patch.setParseStatus("PARSING");
            paperMapper.updateById(patch);
            return paper;
        }
        Paper paper = new Paper();
        paper.setFileId(file.getId());
        paper.setTitle(stripExtension(file.getFileName()));
        paper.setParseStatus("PARSING");
        paper.setPageCount(0);
        paper.setChunkCount(0);
        paper.setCreatedBy(userId);
        paper.setUpdatedBy(userId);
        paperMapper.insert(paper);
        return paper;
    }

    private void persistPages(Long paperId, List<String> pageTexts) {
        paperPageMapper.softDeleteByPaper(paperId);
        for (int i = 0; i < pageTexts.size(); i++) {
            PaperPage page = new PaperPage();
            page.setPaperId(paperId);
            page.setPageNumber(i + 1);
            page.setPageText(pageTexts.get(i));
            page.setCharCount(pageTexts.get(i).length());
            paperPageMapper.insert(page);
        }
    }

    private int persistChunks(Long paperId, List<String> pageTexts) {
        paperChunkMapper.softDeleteByPaper(paperId);
        List<ChunkSplitter.ChunkDraft> drafts = chunkSplitter.split(pageTexts);
        for (ChunkSplitter.ChunkDraft draft : drafts) {
            PaperChunk chunk = new PaperChunk();
            chunk.setPaperId(paperId);
            chunk.setChunkIndex(draft.index());
            chunk.setPageNumber(draft.pageNumber());
            chunk.setSectionTitle(draft.sectionTitle());
            chunk.setChunkText(draft.text());
            chunk.setTokenCount(draft.tokenCount());
            paperChunkMapper.insert(chunk);
        }
        return drafts.size();
    }

    private void ensureProjectLink(StoredFile file, Long paperId, Long userId) {
        Long projectId = file.getProjectId();
        Long exists = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (exists != null && exists > 0) {
            return;
        }
        ProjectPaper link = new ProjectPaper();
        link.setProjectId(projectId);
        link.setPaperId(paperId);
        link.setAddedBy(userId);
        link.setReadingStatus("UNREAD");
        link.setIsFavorite(0);
        link.setCreatedBy(userId);
        link.setUpdatedBy(userId);
        projectPaperMapper.insert(link);
    }

    private void markFailed(Long paperId) {
        Paper patch = new Paper();
        patch.setId(paperId);
        patch.setParseStatus("FAILED");
        paperMapper.updateById(patch);
    }

    private Metadata extractMetadata(PDDocument document, List<String> pageTexts, String fileName) {
        PDDocumentInformation info = document.getDocumentInformation();
        String firstPages = String.join("\n", pageTexts.subList(0, Math.min(2, pageTexts.size())));

        String title = trimToNull(info == null ? null : info.getTitle());
        String source = "PDF_INFO";
        if (title == null) {
            String firstLine = firstNonEmptyLine(pageTexts.isEmpty() ? "" : pageTexts.get(0));
            // 首行是通用章节名（如 Abstract）时不作为标题，回退到文件名，避免出现"标题=Abstract"
            if (firstLine != null && !isGenericHeading(firstLine)) {
                title = firstLine;
                source = "HEURISTIC";
            } else {
                title = stripExtension(fileName);
                source = "FILENAME";
            }
        }
        String author = trimToNull(info == null ? null : info.getAuthor());
        List<String> authors = author == null
                ? List.of()
                : Arrays.stream(author.split("[,;，；]")).map(String::trim).filter(s -> !s.isEmpty()).toList();

        Matcher doiMatcher = DOI_PATTERN.matcher(firstPages);
        String doi = doiMatcher.find() ? doiMatcher.group() : null;

        Integer year = null;
        if (info != null && info.getCreationDate() != null) {
            Calendar calendar = info.getCreationDate();
            year = calendar.get(Calendar.YEAR);
        }
        if (year == null || year < 1900 || year > 2100) {
            Matcher yearMatcher = YEAR_PATTERN.matcher(firstPages);
            year = yearMatcher.find() ? Integer.valueOf(yearMatcher.group()) : null;
        }

        String abstractText = extractAbstract(pageTexts);
        List<String> keywords = extractKeywords(pageTexts);
        String language = detectLanguage(firstPages);

        return new Metadata(title, JsonUtils.toJson(authors), trimToNull(abstractText),
                JsonUtils.toJson(keywords), year, doi, language, source);
    }

    private String extractAbstract(List<String> pageTexts) {
        String joined = String.join("\n", pageTexts);
        String lower = joined.toLowerCase();
        int start = indexOfAny(lower, "abstract", "摘要");
        if (start < 0) {
            return null;
        }
        int contentStart = joined.indexOf('\n', start);
        contentStart = contentStart < 0 ? start : contentStart + 1;
        int end = indexOfAny(lower.substring(Math.min(contentStart, lower.length())),
                "keywords", "关键词", "introduction", "引言");
        int contentEnd = end < 0 ? Math.min(joined.length(), contentStart + 2000) : contentStart + end;
        if (contentEnd <= contentStart) {
            return null;
        }
        return joined.substring(contentStart, Math.min(contentEnd, joined.length())).trim();
    }

    private List<String> extractKeywords(List<String> pageTexts) {
        String joined = String.join("\n", pageTexts);
        String lower = joined.toLowerCase();
        int idx = indexOfAny(lower, "keywords", "关键词", "关键字");
        if (idx < 0) {
            return List.of();
        }
        int lineEnd = joined.indexOf('\n', idx);
        String line = joined.substring(idx, lineEnd < 0 ? Math.min(joined.length(), idx + 200) : lineEnd);
        String cleaned = line.replaceAll("(?i)key\\s*words?\\s*[:：]?", "").replaceAll("关键词|关键字", "")
                .replaceAll("[:：]", "").trim();
        return Arrays.stream(cleaned.split("[,;，；、]")).map(String::trim)
                .filter(s -> !s.isEmpty() && s.length() <= 40).limit(10).toList();
    }

    private String detectLanguage(String text) {
        long cjk = text.codePoints()
                .filter(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN).count();
        long total = text.codePoints().filter(Character::isLetter).count();
        return (total > 0 && (double) cjk / total > 0.3) ? "zh" : "en";
    }

    private int indexOfAny(String text, String... needles) {
        int best = -1;
        for (String needle : needles) {
            int idx = text.indexOf(needle);
            if (idx >= 0 && (best < 0 || idx < best)) {
                best = idx;
            }
        }
        return best;
    }

    private String firstNonEmptyLine(String text) {
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.length() >= 4 && trimmed.length() <= 200) {
                return trimmed;
            }
        }
        return null;
    }

    private String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[ \\t\\u00A0]+", " ")
                .replaceAll("\n{3,}", "\n\n")
                .trim();
    }

    private boolean isGenericHeading(String line) {
        String lower = line.trim().toLowerCase().replaceAll("[：:.]$", "");
        return java.util.Set.of("abstract", "摘要", "introduction", "引言", "references", "参考文献")
                .contains(lower);
    }

    private String stripExtension(String fileName) {
        if (fileName == null) {
            return "未命名文献";
        }
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record Metadata(String title, String authorsJson, String abstractText, String keywordsJson,
                            Integer year, String doi, String language, String source) {
    }
}
