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

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * PDF 批注用例：按用户隔离的读写，访问控制先过文献可见性，再过批注归属。
 * 批注不属于项目，因此不参与项目成员的协作可见性。
 */
@Service
public class AnnotationService {

    private static final Set<String> COLORS = Set.of(
            "BLUE", "GREEN", "YELLOW", "ORANGE", "PINK", "PURPLE", "RED", "INK", "GRAY");
    private static final String DEFAULT_COLOR = "INK";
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

    public List<AnnotationResponse> list(Long paperId, Integer pageNumber, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        return annotationMapper.selectList(new LambdaQueryWrapper<PaperAnnotation>()
                        .eq(PaperAnnotation::getPaperId, paperId)
                        .eq(PaperAnnotation::getUserId, userId)
                        .eq(pageNumber != null, PaperAnnotation::getPageNumber, pageNumber)
                        .eq(PaperAnnotation::getDeleted, 0L)
                        .orderByAsc(PaperAnnotation::getPageNumber)
                        .orderByAsc(PaperAnnotation::getId))
                .stream().map(this::toResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public AnnotationResponse create(Long paperId, Long userId, String roleCode,
                                     AnnotationCreateRequest request) {
        paperService.requireAccessible(paperId, userId, roleCode);
        PaperAnnotation entity = new PaperAnnotation();
        entity.setPaperId(paperId);
        entity.setUserId(userId);
        entity.setPageNumber(request.pageNumber());
        entity.setQuote(trimToNull(request.quote()));
        entity.setComment(trimToNull(request.comment()));
        entity.setColor(normalizeColor(request.color()));
        entity.setRects(toRectsJson(request.rects()));
        annotationMapper.insert(entity);

        PaperAnnotation saved = annotationMapper.selectById(entity.getId());
        auditService.record(userId, "ANNOTATION_CREATE", AUDIT_TARGET, entity.getId(),
                Map.of("paperId", paperId, "pageNumber", request.pageNumber()));
        return toResponse(saved);
    }

    @Transactional(rollbackFor = Exception.class)
    public AnnotationResponse update(Long annotationId, Long userId, String roleCode,
                                     AnnotationUpdateRequest request) {
        PaperAnnotation entity = requireOwned(annotationId, userId);
        paperService.requireAccessible(entity.getPaperId(), userId, roleCode);

        PaperAnnotation patch = new PaperAnnotation();
        patch.setId(entity.getId());
        if (request.comment() != null) {
            patch.setComment(request.comment().trim());
        }
        if (request.color() != null) {
            patch.setColor(normalizeColor(request.color()));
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

    private String normalizeColor(String color) {
        if (color == null || color.isBlank()) {
            return DEFAULT_COLOR;
        }
        String upper = color.trim().toUpperCase();
        if (!COLORS.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的批注颜色：" + color);
        }
        return upper;
    }

    private String toRectsJson(List<NormalizedRect> rects) {
        if (rects == null || rects.isEmpty()) {
            return null;
        }
        return JsonUtils.toJson(rects);
    }

    private AnnotationResponse toResponse(PaperAnnotation entity) {
        NormalizedRect[] rects = JsonUtils.fromJson(entity.getRects(), NormalizedRect[].class);
        return new AnnotationResponse(entity.getId(), entity.getPaperId(), entity.getPageNumber(),
                entity.getQuote(), entity.getComment(), entity.getColor(),
                rects == null ? List.of() : Arrays.asList(rects),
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
