package com.researchos.literature;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.literature.dto.CitationResponse;
import com.researchos.literature.dto.PaperReferenceCreateRequest;
import com.researchos.literature.dto.PaperReferenceResponse;
import com.researchos.literature.dto.PaperVersionCreateRequest;
import com.researchos.literature.dto.PaperVersionResponse;
import com.researchos.literature.mapper.PaperReferenceMapper;
import com.researchos.literature.mapper.PaperVersionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 文献增强用例：引用格式、引用关系、版本档案。
 * 三个能力都以文献为宿主，访问控制统一走 PaperService.requireAccessible。
 */
@Service
public class PaperEnhancementService {

    private final PaperService paperService;
    private final PaperCitationFormatter citationFormatter;
    private final PaperReferenceMapper referenceMapper;
    private final PaperVersionMapper versionMapper;

    public PaperEnhancementService(PaperService paperService, PaperCitationFormatter citationFormatter,
                                   PaperReferenceMapper referenceMapper, PaperVersionMapper versionMapper) {
        this.paperService = paperService;
        this.citationFormatter = citationFormatter;
        this.referenceMapper = referenceMapper;
        this.versionMapper = versionMapper;
    }

    public CitationResponse citation(Long paperId, Long userId, String roleCode, String format) {
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        return new CitationResponse(citationFormatter.format(paper, format));
    }

    public List<PaperReferenceResponse> listReferences(Long paperId, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        return referenceMapper.selectList(new LambdaQueryWrapper<PaperReference>()
                        .eq(PaperReference::getPaperId, paperId)
                        .eq(PaperReference::getDeleted, 0L)
                        .orderByDesc(PaperReference::getId))
                .stream().map(this::toReferenceResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public PaperReferenceResponse addReference(Long paperId, Long userId, String roleCode,
                                               PaperReferenceCreateRequest request) {
        paperService.requireAccessible(paperId, userId, roleCode);
        String title = trimToNull(request.citedTitle());
        String rawText = trimToNull(request.rawText());
        String doi = trimToNull(request.citedDoi());
        if (title == null && rawText == null && doi == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "被引文献标题、DOI 与原始引用文本至少填写一项");
        }
        PaperReference entity = new PaperReference();
        entity.setPaperId(paperId);
        entity.setCitedTitle(title);
        entity.setCitedDoi(doi);
        entity.setCitedYear(request.citedYear());
        entity.setRawText(rawText);
        referenceMapper.insert(entity);
        return toReferenceResponse(referenceMapper.selectById(entity.getId()));
    }

    public void deleteReference(Long paperId, Long referenceId, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        PaperReference entity = referenceMapper.selectById(referenceId);
        if (entity == null || !paperId.equals(entity.getPaperId())
                || (entity.getDeleted() != null && entity.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "引用记录不存在或已删除");
        }
        softDeleteReference(entity.getId());
    }

    public List<PaperVersionResponse> listVersions(Long paperId, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        return versionMapper.selectList(new LambdaQueryWrapper<PaperVersion>()
                        .eq(PaperVersion::getPaperId, paperId)
                        .eq(PaperVersion::getDeleted, 0L)
                        .orderByDesc(PaperVersion::getId))
                .stream().map(this::toVersionResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public PaperVersionResponse addVersion(Long paperId, Long userId, String roleCode,
                                           PaperVersionCreateRequest request) {
        paperService.requireAccessible(paperId, userId, roleCode);
        String label = trimToNull(request.versionLabel());
        if (label == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "版本标识不能为空");
        }
        PaperVersion entity = new PaperVersion();
        entity.setPaperId(paperId);
        entity.setVersionLabel(label);
        entity.setVenue(trimToNull(request.venue()));
        entity.setPublishedAt(request.publishedAt());
        entity.setNote(trimToNull(request.note()));
        versionMapper.insert(entity);
        return toVersionResponse(versionMapper.selectById(entity.getId()));
    }

    public void deleteVersion(Long paperId, Long versionId, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        PaperVersion entity = versionMapper.selectById(versionId);
        if (entity == null || !paperId.equals(entity.getPaperId())
                || (entity.getDeleted() != null && entity.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "版本记录不存在或已删除");
        }
        PaperVersion patch = new PaperVersion();
        patch.setId(entity.getId());
        patch.setDeleted(entity.getId());
        versionMapper.updateById(patch);
    }

    /** 软删除：deleted 写入本行 id，与全库约定一致 */
    private void softDeleteReference(Long referenceId) {
        PaperReference patch = new PaperReference();
        patch.setId(referenceId);
        patch.setDeleted(referenceId);
        referenceMapper.updateById(patch);
    }

    public PaperReferenceResponse toReferenceResponse(PaperReference entity) {
        return new PaperReferenceResponse(entity.getId(), entity.getCitedTitle(), entity.getCitedDoi(),
                entity.getCitedYear(), entity.getRawText(), entity.getCitationIntent(),
                entity.getRelationType(), entity.getAnalysisText(), entity.getEvidencePage(),
                entity.getEvidenceText(), entity.getConfidence(), entity.getAnalysisStatus(),
                entity.getAnalyzedAt(), entity.getCorrectedFlag() != null && entity.getCorrectedFlag() == 1,
                entity.getCorrectedBy(), entity.getCorrectedAt(), entity.getCorrectionNote(),
                entity.getCreatedAt());
    }

    private PaperVersionResponse toVersionResponse(PaperVersion entity) {
        return new PaperVersionResponse(entity.getId(), entity.getVersionLabel(), entity.getVenue(),
                entity.getPublishedAt(), entity.getNote(), entity.getCreatedAt());
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
