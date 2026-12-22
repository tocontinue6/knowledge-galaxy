package com.researchos.integration.zotero.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.annotation.PaperAnnotation;
import com.researchos.annotation.dto.NormalizedRect;
import com.researchos.annotation.mapper.PaperAnnotationMapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.util.JsonUtils;
import com.researchos.file.FileService;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.integration.zotero.config.ZoteroProperties;
import com.researchos.integration.zotero.entity.ExternalResourceMapping;
import com.researchos.integration.zotero.mapper.ExternalResourceMappingMapper;
import com.researchos.integration.zotero.provider.ZoteroConnectionContext;
import com.researchos.integration.zotero.provider.ZoteroProvider;
import com.researchos.literature.Paper;
import com.researchos.literature.mapper.PaperImportMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.parse.PaperIngestSupport;
import com.researchos.task.TaskService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 单条 Zotero 文献导入处理器：元数据映射、疑似重复检查、首个可访问 PDF 下载与解析触发、
 * 批注导入（六类批注、坐标归一化、来源与同步状态、外部映射）与外部资源映射写入。
 * 整条处理在同一事务内，失败回滚避免半成品数据。
 */
@Component
public class ZoteroImportItemProcessor {

    private static final Logger log = LoggerFactory.getLogger(ZoteroImportItemProcessor.class);
    private static final String PROVIDER = "ZOTERO";
    private static final String INTERNAL_PAPER = "PAPER";
    private static final String INTERNAL_FILE = "FILE";
    private static final String INTERNAL_ANNOTATION = "ANNOTATION";
    private static final String DEFAULT_ANNOTATION_COLOR = "#ffd400";
    /** 仅云端存储的附件可从 Web API 下载；linked file / linked url 跳过 */
    private static final Set<String> DOWNLOADABLE_LINK_MODES = Set.of("imported_file", "imported_url");

    private final ExternalResourceMappingMapper mappingMapper;
    private final PaperMapper paperMapper;
    private final PaperImportMapper paperImportMapper;
    private final PaperAnnotationMapper annotationMapper;
    private final FileService fileService;
    private final FileMapper fileMapper;
    private final StorageService storageService;
    private final TaskService taskService;
    private final ZoteroProvider provider;
    private final ZoteroProperties properties;
    private final PaperIngestSupport ingestSupport;

    public ZoteroImportItemProcessor(ExternalResourceMappingMapper mappingMapper,
                                     PaperMapper paperMapper,
                                     PaperImportMapper paperImportMapper,
                                     PaperAnnotationMapper annotationMapper,
                                     FileService fileService,
                                     FileMapper fileMapper,
                                     StorageService storageService,
                                     TaskService taskService,
                                     ZoteroProvider provider,
                                     ZoteroProperties properties,
                                     PaperIngestSupport ingestSupport) {
        this.mappingMapper = mappingMapper;
        this.paperMapper = paperMapper;
        this.paperImportMapper = paperImportMapper;
        this.annotationMapper = annotationMapper;
        this.fileService = fileService;
        this.fileMapper = fileMapper;
        this.storageService = storageService;
        this.taskService = taskService;
        this.provider = provider;
        this.properties = properties;
        this.ingestSupport = ingestSupport;
    }

    @Transactional(rollbackFor = Exception.class)
    public Outcome importItem(ImportContext ctx, ZoteroProvider.ItemSummary summary) {
        ExternalResourceMapping mapping = findMapping(ctx, summary.key(), INTERNAL_PAPER);
        if (mapping != null) {
            return handleMapped(ctx, summary, mapping);
        }
        return createNew(ctx, summary);
    }

    /**
     * 增量同步：仅刷新当前用户已映射条目的元数据并补导入新增批注；未映射条目直接忽略（不自动导入）。
     * 返回 null 表示成功或无需处理，返回文本表示失败原因（由调用方记录，不推进同步游标）。
     */
    @Transactional(rollbackFor = Exception.class)
    public String refreshMapped(ImportContext ctx, ZoteroProvider.ItemSummary summary) {
        ExternalResourceMapping mapping = findMapping(ctx, summary.key(), INTERNAL_PAPER);
        if (mapping == null || !ctx.userId().equals(mapping.getUserId())) {
            return null;
        }
        Long paperId = mapping.getInternalId();
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return null;
        }
        Paper patch = new Paper();
        patch.setId(paperId);
        patch.setTitle(summary.title());
        patch.setAuthors(summary.creators().isEmpty() ? null : JsonUtils.toJson(summary.creators()));
        patch.setPublicationYear(parseYear(summary.year()));
        patch.setJournal(trimToNull(summary.publicationTitle()));
        patch.setDoi(trimToNull(summary.doi()));
        patch.setMetadataSource(PROVIDER);
        patch.setUpdatedBy(ctx.userId());
        paperMapper.updateById(patch);

        ExternalResourceMapping mapPatch = new ExternalResourceMapping();
        mapPatch.setId(mapping.getId());
        mapPatch.setExternalVersion(summary.version());
        mapPatch.setLastSyncedAt(LocalDateTime.now());
        mapPatch.setSyncStatus("SYNCED");
        mappingMapper.updateById(mapPatch);

        if (paper.getFileId() == null || !ctx.includeAnnotations()) {
            return null;
        }
        StoredFile stored = fileMapper.selectById(paper.getFileId());
        if (stored == null || (stored.getDeleted() != null && stored.getDeleted() != 0L)) {
            return null;
        }
        return tryImportAnnotations(ctx, summary, paperId, stored);
    }

    private Outcome handleMapped(ImportContext ctx, ZoteroProvider.ItemSummary summary,
                                 ExternalResourceMapping mapping) {
        Long paperId = mapping.getInternalId();
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return new Outcome("FAILED", "MAPPING_BROKEN", "映射的论文已不存在，无法继续导入", null);
        }
        if (!ctx.refreshMetadata() && !ctx.retryMode()) {
            // 已导入过：仅确保当前项目可见，不重复创建论文
            ingestSupport.ensureProjectLink(ctx.projectId(), paperId, ctx.userId());
            return new Outcome("SKIPPED", "ALREADY_IMPORTED", "该条目已导入，已关联到当前项目", paperId);
        }
        Paper patch = new Paper();
        patch.setId(paperId);
        patch.setTitle(summary.title());
        patch.setAuthors(summary.creators().isEmpty() ? null : JsonUtils.toJson(summary.creators()));
        patch.setPublicationYear(parseYear(summary.year()));
        patch.setJournal(trimToNull(summary.publicationTitle()));
        patch.setDoi(trimToNull(summary.doi()));
        patch.setMetadataSource(PROVIDER);
        patch.setUpdatedBy(ctx.userId());
        paperMapper.updateById(patch);
        ingestSupport.ensureProjectLink(ctx.projectId(), paperId, ctx.userId());

        ExternalResourceMapping mapPatch = new ExternalResourceMapping();
        mapPatch.setId(mapping.getId());
        mapPatch.setExternalVersion(summary.version());
        mapPatch.setLastSyncedAt(LocalDateTime.now());
        mapPatch.setSyncStatus("SYNCED");
        mappingMapper.updateById(mapPatch);

        StoredFile storedForAnnotations = null;
        if (paper.getFileId() == null) {
            AttachmentOutcome attachment = tryImportAttachment(ctx, summary, paperId);
            if (attachment.errorCode() != null) {
                return new Outcome("FAILED", attachment.errorCode(), attachment.errorMessage(), paperId);
            }
            if (attachment.noPdf()) {
                return new Outcome("SUCCEEDED", "NO_PDF", "该条目没有可下载的 PDF 附件，仅导入元数据", paperId);
            }
            storedForAnnotations = attachment.stored();
        } else if (ctx.refreshMetadata() || ctx.retryMode()) {
            StoredFile stored = fileMapper.selectById(paper.getFileId());
            if (stored != null && (stored.getDeleted() == null || stored.getDeleted() == 0L)) {
                storedForAnnotations = stored;
            }
        }
        if (storedForAnnotations != null) {
            String annotationError = tryImportAnnotations(ctx, summary, paperId, storedForAnnotations);
            if (annotationError != null) {
                return new Outcome("FAILED", "ANNOTATION_FAILED", annotationError, paperId);
            }
        }
        return new Outcome("SUCCEEDED", null, null, paperId);
    }

    private Outcome createNew(ImportContext ctx, ZoteroProvider.ItemSummary summary) {
        if (!ctx.allowDuplicates()) {
            Long duplicateId = paperImportMapper.selectDuplicatePaperId(ctx.projectId(),
                    trimToNull(summary.doi()), trimToNull(summary.title()));
            if (duplicateId != null) {
                Paper duplicate = paperMapper.selectById(duplicateId);
                String dupTitle = duplicate == null || duplicate.getTitle() == null ? "未知标题" : duplicate.getTitle();
                return new Outcome("SKIPPED", "DUPLICATE_SUSPECTED",
                        "疑似与已导入论文《" + dupTitle + "》重复，未自动合并；如确认需要，请勾选允许重复后重新导入",
                        duplicateId);
            }
        }
        Paper paper = new Paper();
        paper.setTitle(summary.title());
        paper.setAuthors(summary.creators().isEmpty() ? null : JsonUtils.toJson(summary.creators()));
        paper.setPublicationYear(parseYear(summary.year()));
        paper.setJournal(trimToNull(summary.publicationTitle()));
        paper.setDoi(trimToNull(summary.doi()));
        paper.setParseStatus("PENDING");
        paper.setPageCount(0);
        paper.setChunkCount(0);
        paper.setMetadataSource(PROVIDER);
        paper.setCreatedBy(ctx.userId());
        paper.setUpdatedBy(ctx.userId());
        paperMapper.insert(paper);
        ingestSupport.ensureProjectLink(ctx.projectId(), paper.getId(), ctx.userId());

        ExternalResourceMapping mapping = new ExternalResourceMapping();
        mapping.setUserId(ctx.userId());
        mapping.setIntegrationId(ctx.integrationId());
        mapping.setProvider(PROVIDER);
        mapping.setExternalLibraryType(ctx.libraryType());
        mapping.setExternalLibraryId(ctx.libraryId());
        mapping.setExternalKey(summary.key());
        mapping.setExternalVersion(summary.version());
        mapping.setInternalType(INTERNAL_PAPER);
        mapping.setInternalId(paper.getId());
        mapping.setSyncStatus("SYNCED");
        mapping.setLastSyncedAt(LocalDateTime.now());
        mappingMapper.insert(mapping);

        AttachmentOutcome attachment = tryImportAttachment(ctx, summary, paper.getId());
        if (attachment.errorCode() != null) {
            // 论文与映射保留，条目标记失败，重试时走已映射路径补下载附件
            return new Outcome("FAILED", attachment.errorCode(), attachment.errorMessage(), paper.getId());
        }
        if (attachment.noPdf()) {
            return new Outcome("SUCCEEDED", "NO_PDF", "该条目没有可下载的 PDF 附件，仅导入元数据", paper.getId());
        }
        String annotationError = tryImportAnnotations(ctx, summary, paper.getId(), attachment.stored());
        if (annotationError != null) {
            return new Outcome("FAILED", "ANNOTATION_FAILED", annotationError, paper.getId());
        }
        return new Outcome("SUCCEEDED", null, null, paper.getId());
    }

    /** 下载首个可访问 PDF 并落盘、关联论文、触发既有解析流程；失败不抛出，返回错误码由条目记录 */
    private AttachmentOutcome tryImportAttachment(ImportContext ctx, ZoteroProvider.ItemSummary summary,
                                                  Long paperId) {
        try {
            ZoteroProvider.ItemDetail detail = provider.getItem(ctx.connection(),
                    ctx.libraryType(), ctx.libraryId(), summary.key());
            ZoteroProvider.AttachmentInfo pdf = null;
            for (ZoteroProvider.AttachmentInfo attachment : detail.attachments()) {
                String contentType = attachment.contentType() == null ? "" : attachment.contentType().toLowerCase();
                String linkMode = attachment.linkMode() == null ? "" : attachment.linkMode().toLowerCase();
                if (contentType.contains("pdf") && DOWNLOADABLE_LINK_MODES.contains(linkMode)) {
                    pdf = attachment;
                    break;
                }
            }
            if (pdf == null) {
                return new AttachmentOutcome(true, null, null, null);
            }
            ZoteroProvider.FileContent content = provider.downloadAttachment(ctx.connection(),
                    ctx.libraryType(), ctx.libraryId(), pdf.key());
            if (content == null || content.bytes() == null || content.bytes().length == 0) {
                return new AttachmentOutcome(false, "ATTACHMENT_FAILED", "PDF 附件下载为空", null);
            }
            long maxBytes = (long) properties.getMaxPdfSizeMb() * 1024L * 1024L;
            if (content.bytes().length > maxBytes) {
                return new AttachmentOutcome(false, "ATTACHMENT_TOO_LARGE",
                        "PDF 附件超过 " + properties.getMaxPdfSizeMb() + "MB 限制", null);
            }
            String fileName = pdf.title() == null || pdf.title().isBlank()
                    ? summary.title() : pdf.title();
            StoredFile stored = fileService.storePdfBytes(ctx.projectId(), ctx.userId(), fileName, content.bytes());
            Paper patch = new Paper();
            patch.setId(paperId);
            patch.setFileId(stored.getId());
            patch.setUpdatedBy(ctx.userId());
            paperMapper.updateById(patch);
            if (!"COMPLETED".equals(stored.getProcessStatus())) {
                taskService.createParseTask(ctx.projectId(), ctx.userId(), stored.getId());
            }
            ensureFileMapping(ctx, pdf.key(), stored.getId());
            return new AttachmentOutcome(false, null, null, stored);
        } catch (BusinessException ex) {
            log.warn("Zotero 附件导入失败 itemKey={} cause={}", summary.key(), ex.getMessage());
            return new AttachmentOutcome(false, "ATTACHMENT_FAILED", truncate(ex.getMessage(), 300), null);
        } catch (RuntimeException ex) {
            log.warn("Zotero 附件导入异常 itemKey={} cause={}", summary.key(), ex.getClass().getSimpleName());
            return new AttachmentOutcome(false, "ATTACHMENT_FAILED", "PDF 附件处理失败", null);
        }
    }

    /**
     * 导入条目批注：六类批注映射、PDF 坐标归一化、颜色原样保留、来源 ZOTERO 且同步状态 SYNCED。
     * 旋转页或缺少页面尺寸时不转换坐标（rects 留空，阅读器按文本锚点降级定位），不静默错位。
     */
    private String tryImportAnnotations(ImportContext ctx, ZoteroProvider.ItemSummary summary,
                                        Long paperId, StoredFile stored) {
        if (!ctx.includeAnnotations() || stored == null) {
            return null;
        }
        try {
            List<ZoteroProvider.AnnotationInfo> annotations = provider.getItemAnnotations(
                    ctx.connection(), ctx.libraryType(), ctx.libraryId(), summary.key());
            if (annotations.isEmpty()) {
                return null;
            }
            List<PageSize> pageSizes = readPageSizes(stored);
            for (ZoteroProvider.AnnotationInfo info : annotations) {
                importOneAnnotation(ctx, info, paperId, stored, pageSizes);
            }
            log.info("Zotero 批注导入完成 paperId={} itemKey={} count={}",
                    paperId, summary.key(), annotations.size());
            return null;
        } catch (BusinessException ex) {
            log.warn("Zotero 批注导入失败 itemKey={} cause={}", summary.key(), ex.getMessage());
            return truncate(ex.getMessage(), 300);
        } catch (RuntimeException ex) {
            log.warn("Zotero 批注导入异常 itemKey={} cause={}", summary.key(), ex.getClass().getSimpleName());
            return "批注导入失败";
        }
    }

    private void importOneAnnotation(ImportContext ctx, ZoteroProvider.AnnotationInfo info, Long paperId,
                                     StoredFile stored, List<PageSize> pageSizes) {
        String type = mapAnnotationType(info.annotationType());
        String color = normalizeColor(info.annotationColor());
        Map<?, ?> position = parsePosition(info.positionJson());
        int pageNumber = 1;
        Integer pageIndex = intOf(position.get("pageIndex"));
        if (pageIndex != null && pageIndex >= 0) {
            pageNumber = pageIndex + 1;
        }
        PageSize pageSize = pageNumber >= 1 && pageNumber <= pageSizes.size()
                ? pageSizes.get(pageNumber - 1) : null;
        // 旋转页暂不做坐标换算：保留原始位置到 extra，rects 留空由前端按文本锚点降级
        boolean canConvert = pageSize != null && pageSize.width() > 0 && pageSize.height() > 0
                && pageSize.rotation() % 360 == 0;
        List<NormalizedRect> rects = new ArrayList<>();
        List<List<Map<String, Object>>> inkPaths = null;
        if (canConvert) {
            rects = convertRects(position.get("rects"), pageSize);
            if ("INK".equals(type)) {
                inkPaths = convertInkPaths(position.get("paths"), pageSize);
            }
        }
        String quote = null;
        String comment;
        if ("HIGHLIGHT".equals(type) || "UNDERLINE".equals(type)) {
            quote = trimToNull(info.annotationText());
            comment = trimToNull(info.annotationComment());
        } else if ("TEXT".equals(type)) {
            comment = trimToNull(info.annotationComment());
            if (comment == null) {
                comment = trimToNull(info.annotationText());
            }
        } else if ("NOTE".equals(type)) {
            comment = trimToNull(info.annotationText());
        } else {
            comment = trimToNull(info.annotationComment());
        }
        Map<String, Object> extraMap = new LinkedHashMap<>();
        if (inkPaths != null && !inkPaths.isEmpty()) {
            extraMap.put("inkPaths", inkPaths);
        }
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("key", info.key());
        raw.put("version", info.version());
        raw.put("annotationType", info.annotationType());
        if (info.positionJson() != null) {
            raw.put("annotationPosition", info.positionJson());
        }
        if (info.sortIndex() != null) {
            raw.put("annotationSortIndex", info.sortIndex());
        }
        extraMap.put("zoteroRaw", raw);
        String extraJson = JsonUtils.toJson(extraMap);
        if (extraJson.length() > 40000) {
            extraMap.remove("zoteroRaw");
            extraJson = JsonUtils.toJson(extraMap);
        }
        String rectsJson = rects.isEmpty() ? null : JsonUtils.toJson(rects);
        String tagsJson = info.tags().isEmpty() ? null : JsonUtils.toJson(info.tags());
        BigDecimal pageWidth = pageSize == null ? null : BigDecimal.valueOf(pageSize.width());
        BigDecimal pageHeight = pageSize == null ? null : BigDecimal.valueOf(pageSize.height());
        String sortIndex = truncate(info.sortIndex(), 128);

        ExternalResourceMapping mapping = findMapping(ctx, info.key(), INTERNAL_ANNOTATION);
        if (mapping != null) {
            PaperAnnotation existing = annotationMapper.selectById(mapping.getInternalId());
            if (existing != null && (existing.getDeleted() == null || existing.getDeleted() == 0L)) {
                if (mapping.getExternalVersion() != null && mapping.getExternalVersion() >= info.version()) {
                    return;
                }
                annotationMapper.update(null, new LambdaUpdateWrapper<PaperAnnotation>()
                        .eq(PaperAnnotation::getId, existing.getId())
                        .set(PaperAnnotation::getQuote, quote)
                        .set(PaperAnnotation::getComment, comment)
                        .set(PaperAnnotation::getColor, color)
                        .set(PaperAnnotation::getAnnotationType, type)
                        .set(PaperAnnotation::getPageNumber, pageNumber)
                        .set(PaperAnnotation::getRects, rectsJson)
                        .set(PaperAnnotation::getExtra, extraJson)
                        .set(PaperAnnotation::getTags, tagsJson)
                        .set(PaperAnnotation::getPageWidth, pageWidth)
                        .set(PaperAnnotation::getPageHeight, pageHeight)
                        .set(PaperAnnotation::getPdfFileHash, stored.getChecksum())
                        .set(PaperAnnotation::getAnnotationSortIndex, sortIndex)
                        .set(PaperAnnotation::getSource, PROVIDER)
                        .set(PaperAnnotation::getSyncStatus, "SYNCED"));
                mappingMapper.update(null, new LambdaUpdateWrapper<ExternalResourceMapping>()
                        .eq(ExternalResourceMapping::getId, mapping.getId())
                        .set(ExternalResourceMapping::getExternalVersion, info.version())
                        .set(ExternalResourceMapping::getLastSyncedAt, LocalDateTime.now())
                        .set(ExternalResourceMapping::getSyncStatus, "SYNCED"));
                return;
            }
        }
        PaperAnnotation entity = new PaperAnnotation();
        entity.setPaperId(paperId);
        entity.setPdfId(stored.getId());
        entity.setUserId(ctx.userId());
        entity.setPageNumber(pageNumber);
        entity.setQuote(quote);
        entity.setComment(comment);
        entity.setColor(color);
        entity.setAnnotationType(type);
        entity.setStatus("ACTIVE");
        entity.setRects(rectsJson);
        entity.setExtra(extraJson);
        entity.setSource(PROVIDER);
        entity.setSyncStatus("SYNCED");
        entity.setTags(tagsJson);
        entity.setPageWidth(pageWidth);
        entity.setPageHeight(pageHeight);
        entity.setPdfFileHash(stored.getChecksum());
        entity.setAnnotationSortIndex(sortIndex);
        annotationMapper.insert(entity);
        if (mapping == null) {
            ExternalResourceMapping newMapping = new ExternalResourceMapping();
            newMapping.setUserId(ctx.userId());
            newMapping.setIntegrationId(ctx.integrationId());
            newMapping.setProvider(PROVIDER);
            newMapping.setExternalLibraryType(ctx.libraryType());
            newMapping.setExternalLibraryId(ctx.libraryId());
            newMapping.setExternalKey(info.key());
            newMapping.setExternalVersion(info.version());
            newMapping.setInternalType(INTERNAL_ANNOTATION);
            newMapping.setInternalId(entity.getId());
            newMapping.setSyncStatus("SYNCED");
            newMapping.setLastSyncedAt(LocalDateTime.now());
            mappingMapper.insert(newMapping);
        }
    }

    /** 读取 PDF 页面尺寸与旋转（用于 Zotero 点坐标到归一化坐标换算） */
    private List<PageSize> readPageSizes(StoredFile stored) {
        List<PageSize> result = new ArrayList<>();
        try {
            Path path = storageService.resolve(stored.getStorageKey());
            try (PDDocument document = Loader.loadPDF(path.toFile())) {
                for (int i = 0; i < document.getNumberOfPages(); i++) {
                    PDPage page = document.getPage(i);
                    PDRectangle box = page.getCropBox();
                    double width = box == null ? 0 : box.getWidth();
                    double height = box == null ? 0 : box.getHeight();
                    if (width <= 0 || height <= 0) {
                        PDRectangle media = page.getMediaBox();
                        width = media == null ? 0 : media.getWidth();
                        height = media == null ? 0 : media.getHeight();
                    }
                    result.add(new PageSize(width, height, page.getRotation()));
                }
            }
        } catch (Exception ex) {
            log.warn("读取 PDF 页面尺寸失败 fileId={} cause={}", stored.getId(), ex.getClass().getSimpleName());
        }
        return result;
    }

    /** Zotero rects 为 PDF 点坐标（原点左下、y 向上），转为归一化坐标（原点左上、y 向下） */
    private List<NormalizedRect> convertRects(Object rectsValue, PageSize page) {
        List<NormalizedRect> result = new ArrayList<>();
        if (!(rectsValue instanceof List<?> list)) {
            return result;
        }
        for (Object raw : list) {
            if (!(raw instanceof List<?> coords) || coords.size() < 4) {
                continue;
            }
            Double x1 = doubleOf(coords.get(0));
            Double y1 = doubleOf(coords.get(1));
            Double x2 = doubleOf(coords.get(2));
            Double y2 = doubleOf(coords.get(3));
            if (x1 == null || y1 == null || x2 == null || y2 == null) {
                continue;
            }
            double left = clamp01(Math.min(x1, x2) / page.width());
            double right = clamp01(Math.max(x1, x2) / page.width());
            double top = clamp01(1.0 - Math.max(y1, y2) / page.height());
            double bottom = clamp01(1.0 - Math.min(y1, y2) / page.height());
            double width = right - left;
            double height = bottom - top;
            if (width <= 0.0005 || height <= 0.0005) {
                continue;
            }
            result.add(new NormalizedRect(round5(left), round5(top), round5(width), round5(height)));
        }
        return result;
    }

    private List<List<Map<String, Object>>> convertInkPaths(Object pathsValue, PageSize page) {
        List<List<Map<String, Object>>> result = new ArrayList<>();
        if (!(pathsValue instanceof List<?> paths)) {
            return result;
        }
        for (Object rawPath : paths) {
            if (!(rawPath instanceof List<?> points)) {
                continue;
            }
            List<Map<String, Object>> converted = new ArrayList<>();
            for (Object rawPoint : points) {
                if (!(rawPoint instanceof List<?> coords) || coords.size() < 2) {
                    continue;
                }
                Double x = doubleOf(coords.get(0));
                Double y = doubleOf(coords.get(1));
                if (x == null || y == null) {
                    continue;
                }
                Map<String, Object> point = new LinkedHashMap<>();
                point.put("x", round5(clamp01(x / page.width())));
                point.put("y", round5(clamp01(1.0 - y / page.height())));
                converted.add(point);
            }
            if (converted.size() >= 2) {
                result.add(converted);
            }
        }
        return result;
    }

    private void ensureFileMapping(ImportContext ctx, String attachmentKey, Long fileId) {
        ExternalResourceMapping existing = findMapping(ctx, attachmentKey, INTERNAL_FILE);
        if (existing != null) {
            return;
        }
        ExternalResourceMapping mapping = new ExternalResourceMapping();
        mapping.setUserId(ctx.userId());
        mapping.setIntegrationId(ctx.integrationId());
        mapping.setProvider(PROVIDER);
        mapping.setExternalLibraryType(ctx.libraryType());
        mapping.setExternalLibraryId(ctx.libraryId());
        mapping.setExternalKey(attachmentKey);
        mapping.setInternalType(INTERNAL_FILE);
        mapping.setInternalId(fileId);
        mapping.setSyncStatus("SYNCED");
        mapping.setLastSyncedAt(LocalDateTime.now());
        mappingMapper.insert(mapping);
    }

    /** 映射按用户隔离：不同用户导入同一条目各自创建论文、文件与批注，避免关联到他人数据 */
    private ExternalResourceMapping findMapping(ImportContext ctx, String externalKey, String internalType) {
        List<ExternalResourceMapping> rows = mappingMapper.selectList(
                new LambdaQueryWrapper<ExternalResourceMapping>()
                        .eq(ExternalResourceMapping::getUserId, ctx.userId())
                        .eq(ExternalResourceMapping::getProvider, PROVIDER)
                        .eq(ExternalResourceMapping::getExternalLibraryType, ctx.libraryType())
                        .eq(ExternalResourceMapping::getExternalLibraryId, ctx.libraryId())
                        .eq(ExternalResourceMapping::getExternalKey, externalKey)
                        .eq(ExternalResourceMapping::getInternalType, internalType)
                        .eq(ExternalResourceMapping::getDeleted, 0L)
                        .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static String mapAnnotationType(String zoteroType) {
        if (zoteroType == null) {
            return "HIGHLIGHT";
        }
        return switch (zoteroType.trim().toLowerCase()) {
            case "underline" -> "UNDERLINE";
            case "note" -> "NOTE";
            case "text" -> "TEXT";
            case "image" -> "AREA";
            case "ink" -> "INK";
            default -> "HIGHLIGHT";
        };
    }

    private static String normalizeColor(String color) {
        if (color == null || color.isBlank()) {
            return DEFAULT_ANNOTATION_COLOR;
        }
        String trimmed = color.trim();
        return trimmed.matches("^#[0-9a-fA-F]{6}$") ? trimmed.toLowerCase() : DEFAULT_ANNOTATION_COLOR;
    }

    private static Map<?, ?> parsePosition(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        Object parsed = JsonUtils.fromJson(json, Object.class);
        return parsed instanceof Map<?, ?> map ? map : Map.of();
    }

    private static Double doubleOf(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Double.valueOf(text.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private static Integer intOf(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.valueOf(text.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static double round5(double value) {
        return Math.round(value * 100000.0) / 100000.0;
    }

    private static Integer parseYear(String year) {
        if (year == null || year.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(year.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    /** 单条导入上下文：批次、项目、凭证与导入选项 */
    public record ImportContext(
            Long jobId,
            Long userId,
            Long projectId,
            Long integrationId,
            String libraryType,
            String libraryId,
            ZoteroConnectionContext connection,
            boolean refreshMetadata,
            boolean allowDuplicates,
            boolean includeAnnotations,
            boolean retryMode
    ) {
    }

    /** 单条导入结果：SUCCEEDED / SKIPPED / FAILED + 错误码/说明与内部论文 ID */
    public record Outcome(String status, String errorCode, String errorMessage, Long paperId) {
    }

    private record AttachmentOutcome(boolean noPdf, String errorCode, String errorMessage, StoredFile stored) {
    }

    private record PageSize(double width, double height, int rotation) {
    }
}
