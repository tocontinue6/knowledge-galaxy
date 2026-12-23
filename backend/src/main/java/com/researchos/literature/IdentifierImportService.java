package com.researchos.literature;

import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.file.FileService;
import com.researchos.file.FolderService;
import com.researchos.file.StoredFile;
import com.researchos.literature.dto.DoiImportResponse;
import com.researchos.literature.dto.IdentifierImportItemResult;
import com.researchos.literature.dto.IdentifierImportResponse;
import com.researchos.literature.dto.PaperImportRequest;
import com.researchos.literature.dto.PaperImportResponse;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.download.PdfDownloadClient;
import com.researchos.reference.download.PdfDownloadException;
import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.CrossrefClient;
import com.researchos.reference.search.IdentifierLookupClient;
import com.researchos.reference.search.OpenAlexClient;
import com.researchos.reference.search.SemanticScholarClient;
import com.researchos.reference.search.UnpaywallClient;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 按标识符导入文献：支持 DOI、PMID、arXiv ID、ISBN、ADS 条码，支持一次输入多个（每行一个）。
 * 解析元数据后创建项目文献并尝试下载开放获取 PDF，文件与无全文文献均归属到目标文件夹。
 */
@Service
public class IdentifierImportService {

    private static final Logger log = LoggerFactory.getLogger(IdentifierImportService.class);
    private static final Pattern DOI_PATTERN = Pattern.compile("^10\\.\\d{4,9}/\\S+$");
    private static final Pattern ARXIV_NEW_PATTERN = Pattern.compile("^\\d{4}\\.\\d{4,5}(v\\d+)?$");
    private static final Pattern ARXIV_OLD_PATTERN = Pattern.compile("^[a-zA-Z-]+(\\.[A-Za-z]{2})?/\\d{7}(v\\d+)?$");
    private static final Pattern ADS_PATTERN = Pattern.compile("^\\d{4}[A-Za-z][A-Za-z0-9.&]{13,}$");
    private static final Pattern ISBN_PATTERN = Pattern.compile("^(\\d{9}[\\dXx]|\\d{13})$");
    private static final Pattern PMID_PATTERN = Pattern.compile("^\\d{1,9}$");
    private static final String[] DOI_PREFIXES = {
            "https://doi.org/", "http://doi.org/", "https://dx.doi.org/", "http://dx.doi.org/", "doi:"
    };
    private static final int MAX_TITLE_CHARS = 500;
    private static final int MAX_JOURNAL_CHARS = 255;
    private static final int MAX_REASON_CHARS = 300;

    private final ProjectAccessGuard accessGuard;
    private final PaperImportService paperImportService;
    private final PaperMapper paperMapper;
    private final FileService fileService;
    private final FolderService folderService;
    private final TaskService taskService;
    private final CrossrefClient crossrefClient;
    private final OpenAlexClient openAlexClient;
    private final SemanticScholarClient semanticScholarClient;
    private final UnpaywallClient unpaywallClient;
    private final IdentifierLookupClient identifierLookupClient;
    private final PdfDownloadClient pdfDownloadClient;
    private final AuditService auditService;

    public IdentifierImportService(ProjectAccessGuard accessGuard,
                                   PaperImportService paperImportService,
                                   PaperMapper paperMapper,
                                   FileService fileService,
                                   FolderService folderService,
                                   TaskService taskService,
                                   CrossrefClient crossrefClient,
                                   OpenAlexClient openAlexClient,
                                   SemanticScholarClient semanticScholarClient,
                                   UnpaywallClient unpaywallClient,
                                   IdentifierLookupClient identifierLookupClient,
                                   PdfDownloadClient pdfDownloadClient,
                                   AuditService auditService) {
        this.accessGuard = accessGuard;
        this.paperImportService = paperImportService;
        this.paperMapper = paperMapper;
        this.fileService = fileService;
        this.folderService = folderService;
        this.taskService = taskService;
        this.crossrefClient = crossrefClient;
        this.openAlexClient = openAlexClient;
        this.semanticScholarClient = semanticScholarClient;
        this.unpaywallClient = unpaywallClient;
        this.identifierLookupClient = identifierLookupClient;
        this.pdfDownloadClient = pdfDownloadClient;
        this.auditService = auditService;
    }

    public IdentifierImportResponse importIdentifiers(Long projectId, Long userId, String roleCode,
                                                      Long folderId, List<String> identifiers) {
        accessGuard.require(projectId, userId, roleCode);
        long targetFolderId = folderId == null ? 0L : folderId;
        folderService.requireInProject(targetFolderId, projectId);
        List<IdentifierImportItemResult> results = new ArrayList<>();
        int success = 0;
        int duplicate = 0;
        int failed = 0;
        for (String raw : identifiers) {
            String input = raw == null ? "" : raw.trim();
            if (input.isEmpty()) {
                continue;
            }
            IdentifierImportItemResult item = importOne(projectId, userId, roleCode, targetFolderId, input);
            results.add(item);
            if ("SUCCESS".equals(item.status())) {
                success++;
            } else if ("DUPLICATE".equals(item.status())) {
                duplicate++;
            } else {
                failed++;
            }
        }
        return new IdentifierImportResponse(results, success, duplicate, failed);
    }

    /** 兼容原有单 DOI 导入接口：失败与重复按原语义抛业务异常 */
    public DoiImportResponse importByDoi(Long projectId, Long userId, String roleCode, Long folderId, String rawDoi) {
        String doi = normalizeDoi(rawDoi);
        if (doi == null || !DOI_PATTERN.matcher(doi).matches()) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "请输入有效的 DOI（例如 10.1000/xyz123 或 https://doi.org/10.1000/xyz123）");
        }
        accessGuard.require(projectId, userId, roleCode);
        long targetFolderId = folderId == null ? 0L : folderId;
        folderService.requireInProject(targetFolderId, projectId);
        IdentifierImportItemResult item = importOne(projectId, userId, roleCode, targetFolderId, rawDoi);
        if ("DUPLICATE".equals(item.status())) {
            throw new DuplicatePaperException(item.duplicatePaperId(), item.duplicateTitle());
        }
        if (!"SUCCESS".equals(item.status())) {
            throw new BusinessException(ResultCode.NOT_FOUND, item.message());
        }
        return new DoiImportResponse(item.paperId(), projectId, item.title(), item.authors(),
                item.publicationYear(), item.journal(), item.doi(), item.pdfAvailable(), item.fileId(),
                null, item.message());
    }

    private IdentifierImportItemResult importOne(Long projectId, Long userId, String roleCode,
                                                 long folderId, String input) {
        ParsedIdentifier parsed;
        try {
            parsed = parseIdentifier(input);
        } catch (BusinessException ex) {
            return IdentifierImportItemResult.failed(input, "UNKNOWN", input, ex.getMessage());
        }
        AcademicWork work;
        try {
            LookupResult lookup = resolveMetadata(parsed);
            work = lookup.work();
            if (work == null || work.getTitle() == null || work.getTitle().isBlank()) {
                String message = lookup.allFailed()
                        ? parsed.type() + " 元数据服务暂时不可用，请稍后重试"
                        : "未检索到该 " + parsed.type() + " 对应的文献元数据";
                return IdentifierImportItemResult.failed(input, parsed.type(), parsed.value(), message);
            }
        } catch (BusinessException ex) {
            return IdentifierImportItemResult.failed(input, parsed.type(), parsed.value(), ex.getMessage());
        } catch (RuntimeException ex) {
            log.warn("标识符元数据解析异常 input={} cause={}", input, ex.getClass().getSimpleName());
            return IdentifierImportItemResult.failed(input, parsed.type(), parsed.value(),
                    parsed.type() + " 元数据检索失败，请稍后重试");
        }

        String doi = resolveDoi(parsed, work);
        List<String> authors = work.getAuthors() == null ? List.of() : work.getAuthors();
        PaperImportResponse imported;
        try {
            PaperImportRequest request = new PaperImportRequest(
                    truncate(work.getTitle().trim(), MAX_TITLE_CHARS),
                    doi,
                    null,
                    truncate(work.getJournal(), MAX_JOURNAL_CHARS),
                    work.getYear(),
                    authors);
            imported = paperImportService.importPaper(projectId, userId, roleCode, request, folderId);
        } catch (DuplicatePaperException ex) {
            return IdentifierImportItemResult.duplicate(input, parsed.type(), parsed.value(),
                    ex.getDuplicatePaperId(), ex.getDuplicateTitle(), ex.getMessage());
        } catch (BusinessException ex) {
            return IdentifierImportItemResult.failed(input, parsed.type(), parsed.value(), ex.getMessage());
        }

        Paper metadataPatch = new Paper();
        metadataPatch.setId(imported.paperId());
        metadataPatch.setMetadataSource(parsed.type());
        if (work.getAbstractText() != null && !work.getAbstractText().isBlank()) {
            metadataPatch.setAbstractText(work.getAbstractText());
        }
        metadataPatch.setUpdatedBy(userId);
        paperMapper.updateById(metadataPatch);

        boolean pdfAvailable = false;
        Long fileId = null;
        String message;
        if ("ISBN".equals(parsed.type())) {
            message = "已导入图书元数据（ISBN 条目无 PDF 全文）";
        } else {
            PdfOutcome pdfOutcome = tryDownloadPdf(projectId, userId, imported.paperId(), folderId, doi, work);
            pdfAvailable = pdfOutcome.available();
            fileId = pdfOutcome.fileId();
            message = pdfOutcome.message();
        }
        auditService.record(userId, "IDENTIFIER_IMPORT", "PAPER", imported.paperId(),
                Map.of("identifierType", parsed.type(), "identifier", parsed.value(),
                        "pdfAvailable", pdfAvailable, "fileId", fileId == null ? 0L : fileId));
        log.info("标识符导入完成 type={} identifier={} paperId={} pdfAvailable={}",
                parsed.type(), parsed.value(), imported.paperId(), pdfAvailable);
        return new IdentifierImportItemResult(input, parsed.type(), parsed.value(), "SUCCESS",
                imported.paperId(), imported.title(), authors, work.getYear(), work.getJournal(), doi,
                pdfAvailable, fileId, null, null, message);
    }

    private PdfOutcome tryDownloadPdf(Long projectId, Long userId, Long paperId, long folderId,
                                      String doi, AcademicWork work) {
        boolean hasDoi = doi != null && !doi.isBlank();
        boolean hasOaUrl = work.getOaUrl() != null && !work.getOaUrl().isBlank();
        boolean hasLocations = work.getLocations() != null && !work.getLocations().isEmpty();
        if (!hasDoi && !hasOaUrl && !hasLocations) {
            return new PdfOutcome(false, null, "已导入文献元数据（未找到可用的开放获取 PDF 地址）");
        }
        try {
            ReferencePaper reference = new ReferencePaper();
            reference.setId(paperId);
            reference.setDoi(doi);
            reference.setTitle(work.getTitle());
            reference.setOaStatus(work.getOaStatus());
            reference.setOaUrl(work.getOaUrl());
            reference.setLandingPageUrl(work.getLandingPageUrl());
            if (hasLocations) {
                reference.setOaLocations(JsonUtils.toJson(work.getLocations()));
            }
            PdfDownloadClient.ResolvedPdf resolved = pdfDownloadClient.download(reference);
            StoredFile stored = fileService.storePdfBytes(projectId, userId,
                    buildPdfFileName(work.getTitle()), resolved.payload().content(), folderId);
            Paper filePatch = new Paper();
            filePatch.setId(paperId);
            filePatch.setFileId(stored.getId());
            filePatch.setUpdatedBy(userId);
            paperMapper.updateById(filePatch);
            if (!"COMPLETED".equals(stored.getProcessStatus())) {
                TaskRecord task = taskService.createParseTask(projectId, userId, stored.getId());
                if (task == null) {
                    log.debug("解析任务未创建 fileId={}", stored.getId());
                }
            }
            return new PdfOutcome(true, stored.getId(), "已导入文献并获取开放获取 PDF，正在解析全文");
        } catch (PdfDownloadException ex) {
            log.info("标识符导入未获取 PDF paperId={} status={} reason={}", paperId, ex.getStatus(), ex.getMessage());
            return new PdfOutcome(false, null,
                    "已导入文献元数据，未获取到 PDF：" + truncate(ex.getMessage(), MAX_REASON_CHARS));
        } catch (BusinessException ex) {
            log.warn("标识符导入保存 PDF 失败 paperId={} reason={}", paperId, ex.getMessage());
            return new PdfOutcome(false, null,
                    "已导入文献元数据，但保存 PDF 失败：" + truncate(ex.getMessage(), MAX_REASON_CHARS));
        } catch (RuntimeException ex) {
            log.warn("标识符导入 PDF 获取异常 paperId={} cause={}", paperId, ex.getClass().getSimpleName());
            return new PdfOutcome(false, null, "已导入文献元数据，PDF 获取失败，请稍后重试");
        }
    }

    private LookupResult resolveMetadata(ParsedIdentifier parsed) {
        return switch (parsed.type()) {
            case "DOI" -> lookupDoi(parsed.value());
            case "PMID" -> new LookupResult(identifierLookupClient.lookupPmid(parsed.value()), false);
            case "ARXIV" -> new LookupResult(identifierLookupClient.lookupArxiv(parsed.value()), false);
            case "ISBN" -> new LookupResult(identifierLookupClient.lookupIsbn(parsed.value()), false);
            case "ADS" -> new LookupResult(identifierLookupClient.lookupAds(parsed.value()), false);
            default -> new LookupResult(null, false);
        };
    }

    private LookupResult lookupDoi(String doi) {
        AcademicWork best = null;
        AcademicWork openAlexWork = null;
        boolean anySuccess = false;
        try {
            best = crossrefClient.findByDoi(doi).orElse(null);
            anySuccess = true;
        } catch (RuntimeException ex) {
            log.warn("DOI 元数据 Crossref 查询失败 doi={} cause={}", doi, ex.getClass().getSimpleName());
        }
        if (best == null) {
            try {
                best = openAlexClient.findByDoi(doi).orElse(null);
                anySuccess = true;
                if (best != null) {
                    openAlexWork = best;
                }
            } catch (RuntimeException ex) {
                log.warn("DOI 元数据 OpenAlex 查询失败 doi={} cause={}", doi, ex.getClass().getSimpleName());
            }
        }
        if (best == null) {
            try {
                best = semanticScholarClient.findByDoi(doi).orElse(null);
                anySuccess = true;
            } catch (RuntimeException ex) {
                log.warn("DOI 元数据 Semantic Scholar 查询失败 doi={} cause={}", doi, ex.getClass().getSimpleName());
            }
        }
        if (best == null) {
            return new LookupResult(null, !anySuccess);
        }
        if (openAlexWork == null) {
            try {
                openAlexWork = openAlexClient.findByDoi(doi).orElse(null);
            } catch (RuntimeException ex) {
                log.warn("DOI 元数据 OpenAlex 补充失败 doi={} cause={}", doi, ex.getClass().getSimpleName());
            }
        }
        if (openAlexWork != null) {
            best.supplement(openAlexWork);
        }
        if (unpaywallClient.isConfigured()) {
            try {
                unpaywallClient.findByDoi(doi).ifPresent(best::supplement);
            } catch (RuntimeException ex) {
                log.warn("DOI 元数据 Unpaywall 补充失败 doi={} cause={}", doi, ex.getClass().getSimpleName());
            }
        }
        if (best.getDoi() == null || best.getDoi().isBlank()) {
            best.setDoi(doi);
        }
        return new LookupResult(best, false);
    }

    private String resolveDoi(ParsedIdentifier parsed, AcademicWork work) {
        if ("DOI".equals(parsed.type())) {
            return parsed.value();
        }
        String resolved = normalizeDoi(work.getDoi());
        if (resolved != null && DOI_PATTERN.matcher(resolved).matches()) {
            return resolved;
        }
        if ("ARXIV".equals(parsed.type())) {
            return "10.48550/arXiv." + parsed.value();
        }
        return null;
    }

    private ParsedIdentifier parseIdentifier(String raw) {
        String value = raw.trim();
        String upper = value.toUpperCase(Locale.ROOT);
        if (upper.startsWith("DOI:")) {
            return doiIdentifier(value.substring(4));
        }
        if (upper.startsWith("PMID:")) {
            String id = value.substring(5).trim();
            if (!id.matches("^\\d{1,9}$")) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "PMID 格式不正确：" + value);
            }
            return new ParsedIdentifier("PMID", id, value);
        }
        if (upper.startsWith("ARXIV:")) {
            String id = value.substring(6).trim();
            return new ParsedIdentifier("ARXIV", id, value);
        }
        if (upper.startsWith("ISBN:")) {
            String id = value.substring(5).replaceAll("[\\s-]", "");
            if (!ISBN_PATTERN.matcher(id).matches()) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "ISBN 格式不正确：" + value);
            }
            return new ParsedIdentifier("ISBN", id, value);
        }
        if (upper.startsWith("ADS:")) {
            String id = value.substring(4).trim();
            return new ParsedIdentifier("ADS", id, value);
        }
        if (upper.contains("DOI.ORG/") || DOI_PATTERN.matcher(value).matches()) {
            return doiIdentifier(value);
        }
        String compact = value.replaceAll("[\\s-]", "");
        if (ISBN_PATTERN.matcher(compact).matches()) {
            return new ParsedIdentifier("ISBN", compact, value);
        }
        if (ARXIV_NEW_PATTERN.matcher(value).matches() || ARXIV_OLD_PATTERN.matcher(value).matches()) {
            return new ParsedIdentifier("ARXIV", value, value);
        }
        if (PMID_PATTERN.matcher(value).matches()) {
            return new ParsedIdentifier("PMID", value, value);
        }
        if (ADS_PATTERN.matcher(value).matches()) {
            return new ParsedIdentifier("ADS", value, value);
        }
        throw new BusinessException(ResultCode.PARAM_INVALID,
                "无法识别的标识符，请输入 DOI、PMID、arXiv ID、ISBN 或 ADS 条码");
    }

    private ParsedIdentifier doiIdentifier(String raw) {
        String doi = normalizeDoi(raw);
        if (doi == null || !DOI_PATTERN.matcher(doi).matches()) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "请输入有效的 DOI（例如 10.1000/xyz123 或 https://doi.org/10.1000/xyz123）");
        }
        return new ParsedIdentifier("DOI", doi, raw.trim());
    }

    private static String normalizeDoi(String rawDoi) {
        if (rawDoi == null) {
            return null;
        }
        String value = rawDoi.trim();
        for (String prefix : DOI_PREFIXES) {
            if (value.regionMatches(true, 0, prefix, 0, prefix.length())) {
                value = value.substring(prefix.length()).trim();
                break;
            }
        }
        return value.isEmpty() ? null : value;
    }

    private static String buildPdfFileName(String title) {
        String base = title == null ? "identifier-paper" : title.trim();
        base = base.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_");
        if (base.isBlank()) {
            base = "identifier-paper";
        }
        if (base.length() > 120) {
            base = base.substring(0, 120);
        }
        return base + ".pdf";
    }

    private static String truncate(String value, int maxChars) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxChars ? trimmed.substring(0, maxChars) : trimmed;
    }

    private record ParsedIdentifier(String type, String value, String input) {
    }

    private record LookupResult(AcademicWork work, boolean allFailed) {
    }

    private record PdfOutcome(boolean available, Long fileId, String message) {
    }
}
