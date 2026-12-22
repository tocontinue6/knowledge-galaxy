package com.researchos.annotation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.annotation.dto.AnnotationCreateRequest;
import com.researchos.annotation.dto.AnnotationResponse;
import com.researchos.annotation.dto.AnnotationUpdateRequest;
import com.researchos.annotation.dto.NormalizedRect;
import com.researchos.annotation.mapper.PaperAnnotationMapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.PaperService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * PDF 批注用例：按用户隔离的读写，访问控制先过文献可见性，再过批注归属。
 * 批注不属于项目，因此不参与项目成员的协作可见性。
 * 统一批注模型支持六类批注（高亮/下划线/文字批注/便签/区域框选/墨迹），
 * 颜色统一以 hex 存储并兼容历史枚举名；Zotero 导入的批注为只读。
 */
@Service
public class AnnotationService {

    private static final Set<String> LEGACY_COLORS = Set.of(
            "BLUE", "GREEN", "YELLOW", "ORANGE", "PINK", "PURPLE", "RED", "INK", "GRAY");
    private static final String DEFAULT_COLOR = "#f0b429";
    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");
    private static final Set<String> TYPES = Set.of("HIGHLIGHT", "UNDERLINE", "TEXT", "NOTE", "AREA", "INK");
    private static final String DEFAULT_TYPE = "HIGHLIGHT";
    private static final Set<String> SOURCES = Set.of("LOCAL", "ZOTERO");
    private static final String SOURCE_LOCAL = "LOCAL";
    private static final String SOURCE_ZOTERO = "ZOTERO";
    private static final String SYNC_LOCAL_ONLY = "LOCAL_ONLY";
    private static final int MAX_EXTRA_LENGTH = 50000;
    private static final int MAX_TAG_LENGTH = 50;
    private static final int MAX_TAG_COUNT = 20;
    private static final String AUDIT_TARGET = "PAPER_ANNOTATION";

    private final PaperAnnotationMapper annotationMapper;
    private final PaperService paperService;
    private final AuditService auditService;

    public AnnotationService(PaperAnnotationMapper annotationMapper, PaperService paperService,
                             AuditService auditService) {
        this.annotationMapper = annotationMapper;
        this.paperService = paperService;
        this.auditService = auditService;
    }

    public List<AnnotationResponse> list(Long paperId, Integer pageNumber, String type, String source,
                                         String tag, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        String normalizedType = normalizeFilterType(type);
        String normalizedSource = normalizeFilterSource(source);
        String normalizedTag = tag == null ? null : tag.trim();
        return annotationMapper.selectList(new LambdaQueryWrapper<PaperAnnotation>()
                        .eq(PaperAnnotation::getPaperId, paperId)
                        .eq(PaperAnnotation::getUserId, userId)
                        .eq(pageNumber != null, PaperAnnotation::getPageNumber, pageNumber)
                        .eq(normalizedType != null, PaperAnnotation::getAnnotationType, normalizedType)
                        .eq(normalizedSource != null, PaperAnnotation::getSource, normalizedSource)
                        .eq(PaperAnnotation::getDeleted, 0L)
                        .orderByAsc(PaperAnnotation::getPageNumber)
                        .orderByAsc(PaperAnnotation::getId))
                .stream()
                .filter(row -> normalizedTag == null || normalizedTag.isEmpty()
                        || parseTags(row.getTags()).contains(normalizedTag))
                .map(this::toResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public AnnotationResponse create(Long paperId, Long userId, String roleCode,
                                     AnnotationCreateRequest request) {
        paperService.requireAccessible(paperId, userId, roleCode);
        String annotationType = normalizeType(request.annotationType());
        List<String> tags = normalizeTags(request.tags());
        PaperAnnotation entity = new PaperAnnotation();
        entity.setPaperId(paperId);
        entity.setUserId(userId);
        entity.setPageNumber(request.pageNumber());
        entity.setQuote(trimToNull(request.quote()));
        entity.setComment(trimToNull(request.comment()));
        entity.setColor(normalizeColor(request.color()));
        entity.setAnnotationType(annotationType);
        entity.setStatus("ACTIVE");
        entity.setRects(toRectsJson(request.rects()));
        entity.setExtra(serializeExtra(request.extra()));
        entity.setSource(SOURCE_LOCAL);
        entity.setSyncStatus(SYNC_LOCAL_ONLY);
        entity.setTags(tags == null || tags.isEmpty() ? null : JsonUtils.toJson(tags));
        entity.setPageWidth(request.pageWidth());
        entity.setPageHeight(request.pageHeight());
        entity.setPrefixText(trimToNull(request.prefixText()));
        entity.setSuffixText(trimToNull(request.suffixText()));
        entity.setTextOffsetStart(request.textOffsetStart());
        entity.setTextOffsetEnd(request.textOffsetEnd());
        entity.setPdfFileHash(trimToNull(request.pdfFileHash()));
        entity.setAnnotationSortIndex(trimToNull(request.annotationSortIndex()));
        annotationMapper.insert(entity);

        PaperAnnotation saved = annotationMapper.selectById(entity.getId());
        auditService.record(userId, "ANNOTATION_CREATE", AUDIT_TARGET, entity.getId(),
                Map.of("paperId", paperId, "pageNumber", request.pageNumber(), "type", annotationType));
        return toResponse(saved);
    }

    @Transactional(rollbackFor = Exception.class)
    public AnnotationResponse update(Long annotationId, Long userId, String roleCode,
                                     AnnotationUpdateRequest request) {
        PaperAnnotation entity = requireOwned(annotationId, userId);
        paperService.requireAccessible(entity.getPaperId(), userId, roleCode);
        if (SOURCE_ZOTERO.equals(entity.getSource())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "Zotero 导入的批注为只读，不能修改");
        }

        PaperAnnotation patch = new PaperAnnotation();
        patch.setId(entity.getId());
        if (request.comment() != null) {
            patch.setComment(request.comment().trim());
        }
        if (request.color() != null) {
            patch.setColor(normalizeColor(request.color()));
        }
        if (request.tags() != null) {
            List<String> tags = normalizeTags(request.tags());
            patch.setTags(JsonUtils.toJson(tags == null ? List.of() : tags));
        }
        annotationMapper.updateById(patch);

        auditService.record(userId, "ANNOTATION_UPDATE", AUDIT_TARGET, entity.getId(),
                Map.of("paperId", entity.getPaperId()));
        return toResponse(annotationMapper.selectById(entity.getId()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long annotationId, Long userId, String roleCode) {
        PaperAnnotation entity = requireOwned(annotationId, userId);
        paperService.requireAccessible(entity.getPaperId(), userId, roleCode);
        if (SOURCE_ZOTERO.equals(entity.getSource())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "Zotero 导入的批注为只读，不能删除");
        }

        PaperAnnotation patch = new PaperAnnotation();
        patch.setId(entity.getId());
        // 软删除：deleted 写入本行 id，与全库约定一致
        patch.setDeleted(entity.getId());
        annotationMapper.updateById(patch);

        auditService.record(userId, "ANNOTATION_DELETE", AUDIT_TARGET, entity.getId(),
                Map.of("paperId", entity.getPaperId()));
    }

    /** 批注只允许本人读写：这里先做归属判断，避免越权探测他人批注是否存在 */
    private PaperAnnotation requireOwned(Long annotationId, Long userId) {
        PaperAnnotation entity = annotationMapper.selectById(annotationId);
        if (entity == null || (entity.getDeleted() != null && entity.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "批注不存在或已删除");
        }
        if (!entity.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能操作本人的批注");
        }
        return entity;
    }

    /** 颜色统一存 hex；兼容历史枚举名，未知值拒绝 */
    private String normalizeColor(String color) {
        if (color == null || color.isBlank()) {
            return DEFAULT_COLOR;
        }
        String trimmed = color.trim();
        if (HEX_COLOR.matcher(trimmed).matches()) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (LEGACY_COLORS.contains(upper)) {
            return upper;
        }
        throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的批注颜色：" + color);
    }

    private String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return DEFAULT_TYPE;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的批注类型：" + type);
        }
        return upper;
    }

    private String normalizeFilterType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的批注类型：" + type);
        }
        return upper;
    }

    private String normalizeFilterSource(String source) {
        if (source == null || source.isBlank()) {
            return null;
        }
        String upper = source.trim().toUpperCase(Locale.ROOT);
        if (!SOURCES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的批注来源：" + source);
        }
        return upper;
    }

    /** 标签去空、去重并限制数量与长度；入参为 null 表示未传 */
    private List<String> normalizeTags(List<String> tags) {
        if (tags == null) {
            return null;
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String tag : tags) {
            if (tag == null) {
                continue;
            }
            String trimmed = tag.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() > MAX_TAG_LENGTH) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "单个标签不能超过 " + MAX_TAG_LENGTH + " 个字符");
            }
            result.add(trimmed);
            if (result.size() > MAX_TAG_COUNT) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "标签数量不能超过 " + MAX_TAG_COUNT + " 个");
            }
        }
        return new ArrayList<>(result);
    }

    private String serializeExtra(Map<String, Object> extra) {
        if (extra == null || extra.isEmpty()) {
            return null;
        }
        String json = JsonUtils.toJson(extra);
        if (json.length() > MAX_EXTRA_LENGTH) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "扩展信息过大");
        }
        return json;
    }

    private String toRectsJson(List<NormalizedRect> rects) {
        if (rects == null || rects.isEmpty()) {
            return null;
        }
        return JsonUtils.toJson(rects);
    }

    private List<String> parseTags(String json) {
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseExtra(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        Object value = JsonUtils.fromJson(json, Object.class);
        return value instanceof Map<?, ?> ? (Map<String, Object>) value : null;
    }

    private AnnotationResponse toResponse(PaperAnnotation entity) {
        NormalizedRect[] rects = JsonUtils.fromJson(entity.getRects(), NormalizedRect[].class);
        String annotationType = entity.getAnnotationType() == null || entity.getAnnotationType().isBlank()
                ? DEFAULT_TYPE : entity.getAnnotationType();
        String source = entity.getSource() == null || entity.getSource().isBlank()
                ? SOURCE_LOCAL : entity.getSource();
        String syncStatus = entity.getSyncStatus() == null || entity.getSyncStatus().isBlank()
                ? SYNC_LOCAL_ONLY : entity.getSyncStatus();
        return new AnnotationResponse(entity.getId(), entity.getPaperId(), entity.getPageNumber(),
                entity.getQuote(), entity.getComment(), entity.getColor(),
                annotationType, source, syncStatus,
                parseTags(entity.getTags()), parseExtra(entity.getExtra()),
                rects == null ? List.of() : Arrays.asList(rects),
                entity.getPageWidth(), entity.getPageHeight(),
                entity.getPrefixText(), entity.getSuffixText(),
                entity.getTextOffsetStart(), entity.getTextOffsetEnd(),
                entity.getPdfFileHash(), entity.getAnnotationSortIndex(),
                entity.getCreatedAt(), entity.getUpdatedAt());
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
