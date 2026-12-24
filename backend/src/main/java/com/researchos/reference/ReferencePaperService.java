package com.researchos.reference;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.file.storage.StorageService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.reference.download.CorePaperFolderService;
import com.researchos.reference.dto.ReferenceExtractionResponse;
import com.researchos.reference.dto.ReferencePaperResponse;
import com.researchos.reference.dto.ReferenceReaderContextResponse;
import com.researchos.reference.grobid.GrobidClient;
import com.researchos.reference.grobid.GrobidModels.GrobidDocument;
import com.researchos.reference.grobid.GrobidModels.GrobidReference;
import com.researchos.reference.grobid.GrobidTeiParser;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 引用论文自动获取模块（阶段 2）：调用 GROBID 提取核心论文的直接参考文献，
 * 解析为统一对象后入库，并通过 project_id + core_paper_id 关联核心论文。
 *
 * 重新提取时先软删旧记录再写入新记录（唯一键含 deleted，可安全复用）；
 * 旧 biz_paper_reference 与旧引用接口不读写、不迁移。
 */
@Service
public class ReferencePaperService {

    private static final Logger log = LoggerFactory.getLogger(ReferencePaperService.class);
    private static final String MATCH_STATUS_UNMATCHED = "UNMATCHED";
    private static final String DOWNLOAD_STATUS_PENDING = "PENDING";

    private final PaperService paperService;
    private final FileMapper fileMapper;
    private final StorageService storageService;
    private final GrobidClient grobidClient;
    private final GrobidTeiParser grobidTeiParser;
    private final ReferencePaperMapper referencePaperMapper;
    private final TransactionTemplate transactionTemplate;
    private final CorePaperFolderService corePaperFolderService;

    public ReferencePaperService(PaperService paperService, FileMapper fileMapper, StorageService storageService,
                                 GrobidClient grobidClient, GrobidTeiParser grobidTeiParser,
                                 ReferencePaperMapper referencePaperMapper, TransactionTemplate transactionTemplate,
                                 CorePaperFolderService corePaperFolderService) {
        this.paperService = paperService;
        this.fileMapper = fileMapper;
        this.storageService = storageService;
        this.grobidClient = grobidClient;
        this.grobidTeiParser = grobidTeiParser;
        this.referencePaperMapper = referencePaperMapper;
        this.transactionTemplate = transactionTemplate;
        this.corePaperFolderService = corePaperFolderService;
    }

    /**
     * 提取核心论文的直接参考文献并入库，返回结构化列表。
     * 外部 HTTP 调用不放在数据库事务内，仅入库阶段开启事务。
     */
    public ReferenceExtractionResponse extract(Long projectId, Long corePaperId, Long userId, String roleCode) {
        Paper paper = paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        StoredFile file = corePaperFolderService.ensurePlaced(projectId, paper,
                requirePdfFile(paper), userId);
        Path pdfPath = resolvePdfPath(file);

        String teiXml = grobidClient.processFulltextDocument(pdfPath);
        GrobidDocument document = grobidTeiParser.parse(teiXml);

        List<ReferencePaper> saved = transactionTemplate.execute(status ->
                persistExtraction(projectId, corePaperId, userId, document));
        List<ReferencePaperResponse> responses = (saved == null ? List.<ReferencePaper>of() : saved).stream()
                .map(this::toResponse)
                .toList();
        log.info("参考文献提取入库完成 projectId={} corePaperId={} count={}",
                projectId, corePaperId, responses.size());
        return new ReferenceExtractionResponse(projectId, corePaperId,
                document.header().title(), document.header().authors(),
                document.header().year(), document.header().doi(),
                responses.size(), responses);
    }

    /**
     * 查询当前项目下核心论文已入库的引用文献列表（无记录返回空列表）。
     */
    public List<ReferencePaperResponse> list(Long projectId, Long corePaperId, Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        return listActiveEntities(projectId, corePaperId).stream().map(this::toResponse).toList();
    }

    private StoredFile requirePdfFile(Paper paper) {
        if (paper.getFileId() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "该文献缺少原文件，无法提取参考文献");
        }
        StoredFile file = fileMapper.selectById(paper.getFileId());
        if (file == null || (file.getDeleted() != null && file.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献原文件不存在或已删除");
        }
        if (!"PDF".equalsIgnoreCase(file.getFileType())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "仅支持 PDF 文献提取参考文献");
        }
        return file;
    }

    private Path resolvePdfPath(StoredFile file) {
        if (file.getStorageKey() == null || file.getStorageKey().isBlank()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献原文件路径缺失");
        }
        if (!storageService.exists(file.getStorageKey())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献原文件不存在，请重新上传");
        }
        return storageService.resolve(file.getStorageKey());
    }

    private List<ReferencePaper> persistExtraction(Long projectId, Long corePaperId, Long userId,
                                                   GrobidDocument document) {
        // 同一核心论文重新提取：软删旧记录，保留历史可追溯
        referencePaperMapper.update(null, new LambdaUpdateWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .setSql("deleted = id"));

        for (GrobidReference parsed : document.references()) {
            ReferencePaper entity = new ReferencePaper();
            entity.setProjectId(projectId);
            entity.setCorePaperId(corePaperId);
            entity.setSourceType("REFERENCE");
            entity.setReferenceIndex(parsed.index());
            entity.setTeiId(parsed.teiId());
            entity.setTitle(parsed.title());
            entity.setAuthors(JsonUtils.toJson(parsed.authors() == null ? List.of() : parsed.authors()));
            entity.setYear(parsed.year());
            entity.setDoi(parsed.doi());
            entity.setJournal(parsed.journal());
            entity.setReferenceText(parsed.referenceText());
            entity.setCitationContext(JsonUtils.toJson(
                    parsed.citationContexts() == null ? List.of() : parsed.citationContexts()));
            entity.setMatchStatus(MATCH_STATUS_UNMATCHED);
            entity.setDownloadStatus(DOWNLOAD_STATUS_PENDING);
            entity.setYearPriority(com.researchos.reference.candidate.CandidateRules.yearPriority(parsed.year()));
            entity.setIncludedStatus("NOT_INCLUDED");
            entity.setCreatedBy(userId);
            entity.setUpdatedBy(userId);
            entity.setDeleted(0L);
            referencePaperMapper.insert(entity);
        }
        return listActiveEntities(projectId, corePaperId);
    }

    private List<ReferencePaper> listActiveEntities(Long projectId, Long corePaperId) {
        return referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByAsc(ReferencePaper::getReferenceIndex)
                .orderByAsc(ReferencePaper::getId));
    }

    /**
     * 查询阅读器中当前项目文献对应的引用上下文与摘要。
     * 仅当该文献文件属于引用论文下载文件且存在有效引用记录时返回，否则返回 null。
     */
    public ReferenceReaderContextResponse getReaderContext(Long projectId, Long paperId,
                                                           Long userId, String roleCode) {
        Paper paper = paperService.requireAccessibleInProject(projectId, paperId, userId, roleCode);
        if (paper.getFileId() == null) {
            return null;
        }
        List<ReferencePaper> matches = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getFileId, paper.getFileId())
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByAsc(ReferencePaper::getId));
        if (matches.isEmpty()) {
            return null;
        }

        ReferencePaper first = matches.get(0);
        String abstractText = null;
        List<String> contexts = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ReferencePaper item : matches) {
            if (abstractText == null && item.getAbstractText() != null && !item.getAbstractText().isBlank()) {
                abstractText = item.getAbstractText().trim();
            }
            for (String context : toStringList(item.getCitationContext())) {
                String trimmed = context == null ? "" : context.trim();
                if (!trimmed.isEmpty() && seen.add(trimmed)) {
                    contexts.add(trimmed);
                }
            }
        }
        return new ReferenceReaderContextResponse(
                first.getId(), first.getCorePaperId(),
                first.getReferenceIndex() == null ? 0 : first.getReferenceIndex(),
                first.getTitle(), abstractText, contexts);
    }

    /** 将引用文献实体转换为响应（阶段 6 下载服务复用同一映射，避免字段漏项） */
    public ReferencePaperResponse toResponse(ReferencePaper entity) {
        String yearPriority = entity.getYearPriority();
        if (yearPriority == null || yearPriority.isBlank()) {
            yearPriority = com.researchos.reference.candidate.CandidateRules.yearPriority(entity.getYear());
        }
        String sourceType = entity.getSourceType() == null || entity.getSourceType().isBlank()
                ? "REFERENCE" : entity.getSourceType();
        String includedStatus = entity.getIncludedStatus() == null || entity.getIncludedStatus().isBlank()
                ? "NOT_INCLUDED" : entity.getIncludedStatus();
        return new ReferencePaperResponse(
                entity.getId(), entity.getProjectId(), entity.getCorePaperId(), sourceType,
                entity.getReferenceIndex() == null ? 0 : entity.getReferenceIndex(),
                entity.getTeiId(), entity.getTitle(), toStringList(entity.getAuthors()),
                entity.getYear(), entity.getDoi(), entity.getJournal(), entity.getOaStatus(),
                entity.getOaUrl(), entity.getLandingPageUrl(), entity.getOpenalexId(),
                entity.getSemanticScholarId(), entity.getAbstractText(),
                entity.getReferenceText(), toStringList(entity.getCitationContext()),
                entity.getMatchStatus(), entity.getMatchSource(), entity.getMatchConfidence(), entity.getImportanceLevel(),
                entity.getImportanceScore(), entity.getContentRelevance(), entity.getMethodRelevance(),
                entity.getRelevanceType(), yearPriority,
                entity.getCitationType(), entity.getRecommendationReason(),
                entity.getRecommendationConfidence(), entity.getScreeningReason(), entity.getScreeningConfidence(),
                entity.getDownloadStatus(), entity.getFileId(),
                entity.getFilePath(), entity.getFileSource(), entity.getVersionType(), entity.getFailureReason(),
                includedStatus, entity.getIncludedPaperId(), entity.getIncludedAt(),
                entity.getBasicExtractionStatus(), entity.getBasicExtractionError(),
                entity.getBasicExtractionId(),
                entity.getConnectionType(), entity.getAssociationScore(), entity.getRecommendationLevel(),
                entity.getMatchedKnowledgeNodeId(), entity.getMatchedKnowledgeNodeTitle(),
                entity.getMatchedKnowledgeNodeType(), entity.getAssociationReason(),
                entity.getCoreEvidence(), entity.getCandidateEvidence(),
                entity.getEvidenceCompleteness(), entity.getVerificationStatus(),
                entity.getAssociationUpdatedAt());
    }

    private List<String> toStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }
}
