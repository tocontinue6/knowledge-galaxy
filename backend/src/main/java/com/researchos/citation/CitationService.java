package com.researchos.citation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.conversation.Citation;
import com.researchos.conversation.dto.CitationResponse;
import com.researchos.conversation.mapper.CitationMapper;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperService;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.retrieval.dto.RetrievalItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 引用校验与落库。模型给出的引用必须通过五条校验，否则丢弃且不展示：
 * 1) 文献属于当前项目；2) 分块存在且未删除；3) 页码在文献页数范围内；
 * 4) 证据文本是分块原文的子串；5) 相关度达到阈值。
 * 模型未给出有效引用时，回退为本次召回的分块证据，保证回答始终"可追溯"。
 */
@Service
public class CitationService {

    private static final Logger log = LoggerFactory.getLogger(CitationService.class);
    private static final double MIN_SCORE = 0.001;
    private static final int MAX_EVIDENCE_CHARS = 500;
    private static final int MAX_FALLBACK_CITATIONS = 3;

    private final CitationMapper citationMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final PaperMapper paperMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final KnowledgeSourceMapper sourceMapper;
    private final PaperService paperService;

    public CitationService(CitationMapper citationMapper, PaperChunkMapper paperChunkMapper,
                           PaperMapper paperMapper, ProjectPaperMapper projectPaperMapper,
                           KnowledgeRelationMapper relationMapper, KnowledgeSourceMapper sourceMapper,
                           PaperService paperService) {
        this.citationMapper = citationMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.paperMapper = paperMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.relationMapper = relationMapper;
        this.sourceMapper = sourceMapper;
        this.paperService = paperService;
    }

    /**
     * 校验并保存引用，返回真正落库的引用列表。
     */
    public List<CitationResponse> validateAndSave(Long messageId, Long projectId,
                                                  List<ModelCitation> modelCitations,
                                                  List<RetrievalItem> retrievalItems) {
        return validateAndSave(messageId, projectId, null, modelCitations, retrievalItems);
    }

    /**
     * 带独立论文范围的引用校验：projectId 为空时只允许 paperIdScope 绑定的文献通过，
     * 用于未归属项目论文会话；项目会话仍按项目归属校验，paperIdScope 不放开跨项目引用。
     */
    public List<CitationResponse> validateAndSave(Long messageId, Long projectId, Long paperIdScope,
                                                  List<ModelCitation> modelCitations,
                                                  List<RetrievalItem> retrievalItems) {
        return validateAndSave(messageId, projectId, paperIdScope, null, null, modelCitations,
                retrievalItems);
    }

    /**
     * 全局对话引用校验：projectId 与 paperIdScope 均为空时，按当前用户可访问文献校验，
     * 引用只能落在本人创建或关联到本人项目的文献上。
     */
    public List<CitationResponse> validateAndSave(Long messageId, Long projectId, Long paperIdScope,
                                                  Long userId, String roleCode,
                                                  List<ModelCitation> modelCitations,
                                                  List<RetrievalItem> retrievalItems) {
        Map<Long, Double> scoreByChunk = new HashMap<>();
        List<RetrievalItem> chunkItems = new ArrayList<>();
        for (RetrievalItem item : retrievalItems == null ? List.<RetrievalItem>of() : retrievalItems) {
            if ("CHUNK".equals(item.type()) && item.chunkId() != null) {
                scoreByChunk.put(item.chunkId(), item.score());
                chunkItems.add(item);
            }
        }

        List<Validated> validated = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ModelCitation citation : modelCitations == null ? List.<ModelCitation>of() : modelCitations) {
            if (citation == null) {
                continue;
            }
            if (citation.chunkId() != null) {
                if (!seen.add("CHUNK:" + citation.chunkId())) {
                    continue;
                }
                Validated result = validateOne(projectId, paperIdScope, userId, roleCode,
                        citation.chunkId(), citation.quote(),
                        scoreByChunk.getOrDefault(citation.chunkId(), 0d));
                if (result != null) {
                    validated.add(result);
                }
            } else if (citation.relationId() != null) {
                if (!seen.add("RELATION:" + citation.relationId())) {
                    continue;
                }
                Validated result = validateRelation(projectId, citation.relationId(), citation.quote());
                if (result != null) {
                    validated.add(result);
                }
            }
        }

        if (validated.isEmpty()) {
            validated = fallback(projectId, paperIdScope, userId, roleCode, chunkItems);
        }
        if (validated.isEmpty()) {
            return List.of();
        }

        List<CitationResponse> responses = new ArrayList<>(validated.size());
        for (Validated item : validated) {
            responses.add(persist(messageId, item));
        }
        log.info("引用校验完成 messageId={} valid={} modelProvided={}", messageId, responses.size(),
                modelCitations == null ? 0 : modelCitations.size());
        return responses;
    }

    /**
     * 选区提问兜底：模型与召回回退都没给出所选文献的引用时，补一条该文献分块的引用，
     * 优先选中页所在分块，保证回答至少有一条可跳回原文的引用。
     */
    public CitationResponse ensurePaperCitation(Long messageId, Long projectId, Long paperId,
                                                Integer pageFrom, Integer pageTo) {
        return ensurePaperCitation(messageId, projectId, null, paperId, pageFrom, pageTo);
    }

    public CitationResponse ensurePaperCitation(Long messageId, Long projectId, Long paperIdScope,
                                                Long paperId, Integer pageFrom, Integer pageTo) {
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paperId)
                .eq(PaperChunk::getDeleted, 0L)
                .ge(pageFrom != null, PaperChunk::getPageNumber, pageFrom)
                .le(pageTo != null, PaperChunk::getPageNumber, pageTo)
                .orderByAsc(PaperChunk::getChunkIndex)
                .last("LIMIT 1"));
        if (chunks.isEmpty()) {
            chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                    .eq(PaperChunk::getPaperId, paperId)
                    .eq(PaperChunk::getDeleted, 0L)
                    .orderByAsc(PaperChunk::getChunkIndex)
                    .last("LIMIT 1"));
        }
        if (chunks.isEmpty()) {
            return null;
        }
        PaperChunk chunk = chunks.get(0);
        Validated validated = validateOne(projectId, paperIdScope, null, null, chunk.getId(),
                truncate(chunk.getChunkText(), 160), 1d);
        return validated == null ? null : persist(messageId, validated);
    }

    private CitationResponse persist(Long messageId, Validated item) {
        Citation row = new Citation();
        row.setMessageId(messageId);
        row.setPaperId(item.paperId());
        row.setChunkId(item.chunkId());
        row.setRelationId(item.relationId());
        row.setEvidenceType(item.evidenceType());
        row.setPageNumber(item.pageNumber());
        row.setParagraphIndex(item.paragraphIndex());
        row.setEvidenceText(item.evidenceText());
        row.setScore(BigDecimal.valueOf(item.score()).setScale(4, RoundingMode.HALF_UP));
        citationMapper.insert(row);
        return new CitationResponse(row.getId(), item.paperId(), item.paperTitle(),
                item.chunkId(), item.pageNumber(), item.paragraphIndex(), item.evidenceText(),
                row.getScore(), item.relationId(), item.evidenceType());
    }

    /** DOCX 选区兜底：按段落序号补一条该段落的分块引用 */
    public CitationResponse ensureParagraphCitation(Long messageId, Long projectId, Long paperId,
                                                    Integer paragraphIndex) {
        return ensureParagraphCitation(messageId, projectId, null, paperId, paragraphIndex);
    }

    public CitationResponse ensureParagraphCitation(Long messageId, Long projectId, Long paperIdScope,
                                                    Long paperId, Integer paragraphIndex) {
        if (paragraphIndex == null) {
            return null;
        }
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paperId)
                .eq(PaperChunk::getParagraphIndex, paragraphIndex)
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex)
                .last("LIMIT 1"));
        if (chunks.isEmpty()) {
            return null;
        }
        PaperChunk chunk = chunks.get(0);
        Validated validated = validateOne(projectId, paperIdScope, null, null, chunk.getId(),
                truncate(chunk.getChunkText(), 160), 1d);
        return validated == null ? null : persist(messageId, validated);
    }

    public List<CitationResponse> listByMessage(Long messageId) {
        List<Citation> rows = citationMapper.selectList(new LambdaQueryWrapper<Citation>()
                .eq(Citation::getMessageId, messageId)
                .eq(Citation::getDeleted, 0L)
                .orderByAsc(Citation::getId));
        List<CitationResponse> result = new ArrayList<>(rows.size());
        for (Citation row : rows) {
            Paper paper = paperMapper.selectById(row.getPaperId());
            result.add(new CitationResponse(row.getId(), row.getPaperId(),
                    paper == null ? "" : safe(paper.getTitle()), row.getChunkId(),
                    row.getPageNumber(), row.getParagraphIndex(), row.getEvidenceText(),
                    row.getScore(), row.getRelationId(),
                    row.getEvidenceType() == null ? "CHUNK" : row.getEvidenceType()));
        }
        return result;
    }

    private List<Validated> fallback(Long projectId, Long paperIdScope, Long userId, String roleCode,
                                     List<RetrievalItem> chunkItems) {
        List<Validated> result = new ArrayList<>();
        Set<Long> fallbackSeen = new HashSet<>();
        for (RetrievalItem item : chunkItems) {
            if (result.size() >= MAX_FALLBACK_CITATIONS) {
                break;
            }
            if (item.chunkId() == null || !fallbackSeen.add(item.chunkId())) {
                continue;
            }
            PaperChunk chunk = paperChunkMapper.selectById(item.chunkId());
            if (chunk == null || chunk.getChunkText() == null) {
                continue;
            }
            Validated validated = validateOne(projectId, paperIdScope, userId, roleCode,
                    item.chunkId(), truncate(chunk.getChunkText(), 160), item.score());
            if (validated != null) {
                result.add(validated);
            }
        }
        return result;
    }

    private Validated validateOne(Long projectId, Long paperIdScope, Long userId, String roleCode,
                                  Long chunkId, String quote, double score) {
        PaperChunk chunk = paperChunkMapper.selectById(chunkId);
        if (chunk == null || (chunk.getDeleted() != null && chunk.getDeleted() != 0L)) {
            return null;
        }
        Long paperId = chunk.getPaperId();
        if (paperId == null || !paperAllowed(projectId, paperIdScope, userId, roleCode, paperId)) {
            return null;
        }
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return null;
        }
        Integer pageNumber = chunk.getPageNumber();
        if (pageNumber == null || pageNumber < 1) {
            return null;
        }
        if (paper.getPageCount() != null && pageNumber > paper.getPageCount()) {
            return null;
        }
        String normalizedQuote = normalize(quote);
        if (normalizedQuote.isEmpty() || !normalize(chunk.getChunkText()).contains(normalizedQuote)) {
            return null;
        }
        if (score < MIN_SCORE) {
            return null;
        }
        return new Validated(paperId, safe(paper.getTitle()), chunkId, pageNumber,
                chunk.getParagraphIndex(), truncate(quote.trim(), MAX_EVIDENCE_CHARS), score,
                null, "CHUNK");
    }

    /**
     * 关系引用校验：关系必须存在、未删除、已审核且属于当前项目；
     * 引文必须能在关系主证据或关系名下证据中原样找到；
     * paper_id 解析不到时丢弃该引用（biz_citation.paper_id 非空）。
     */
    private Validated validateRelation(Long projectId, Long relationId, String quote) {
        KnowledgeRelation relation = relationMapper.selectById(relationId);
        if (relation == null || (relation.getDeleted() != null && relation.getDeleted() != 0L)) {
            return null;
        }
        if (!"APPROVED".equals(relation.getReviewStatus())) {
            return null;
        }
        if (projectId == null || !projectId.equals(relation.getProjectId())) {
            return null;
        }
        double score = relation.getConfidence() == null ? 0.5d : relation.getConfidence().doubleValue();
        if (score < MIN_SCORE) {
            return null;
        }

        List<KnowledgeSource> sources = sourceMapper.selectList(
                new LambdaQueryWrapper<KnowledgeSource>()
                        .eq(KnowledgeSource::getRelationId, relationId)
                        .eq(KnowledgeSource::getDeleted, 0L)
                        .orderByAsc(KnowledgeSource::getId));

        Long paperId = relation.getPaperId();
        Integer pageNumber = relation.getEvidencePage();
        String evidenceText = relation.getEvidenceText();
        String normalizedQuote = normalize(quote);
        if (!normalizedQuote.isEmpty()) {
            boolean matched = containsNormalized(evidenceText, normalizedQuote);
            if (!matched) {
                for (KnowledgeSource source : sources) {
                    if (source.getPaperId() == null
                            || !containsNormalized(source.getEvidenceText(), normalizedQuote)) {
                        continue;
                    }
                    paperId = source.getPaperId();
                    pageNumber = source.getPageNumber();
                    evidenceText = source.getEvidenceText();
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return null;
            }
        } else if ((evidenceText == null || evidenceText.isBlank())) {
            KnowledgeSource first = sources.stream()
                    .filter(source -> source.getPaperId() != null)
                    .findFirst()
                    .orElse(null);
            if (first != null) {
                paperId = first.getPaperId();
                pageNumber = first.getPageNumber();
                evidenceText = first.getEvidenceText();
            }
        }
        if (paperId == null) {
            paperId = sources.stream().map(KnowledgeSource::getPaperId)
                    .filter(Objects::nonNull).findFirst().orElse(null);
        }
        if (paperId == null) {
            return null;
        }
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return null;
        }
        String display = quote == null || quote.isBlank() ? evidenceText : quote.trim();
        // 关系引用的 chunk_id 固定为空，原文位置由 paperId + pageNumber 与 relationId 共同定位
        return new Validated(paperId, safe(paper.getTitle()), null, pageNumber, null,
                truncate(display, MAX_EVIDENCE_CHARS), score, relationId, "RELATION");
    }

    private boolean containsNormalized(String text, String normalizedQuote) {
        return text != null && !text.isBlank() && normalize(text).contains(normalizedQuote);
    }

    /** 项目会话按项目归属校验；独立论文会话仅允许绑定文献；全局对话按用户可访问文献校验 */
    private boolean paperAllowed(Long projectId, Long paperIdScope, Long userId, String roleCode,
                                 Long paperId) {
        if (projectId != null) {
            return paperInProject(paperId, projectId);
        }
        if (paperIdScope != null) {
            return paperIdScope.equals(paperId);
        }
        return userId != null && paperService.canAccess(paperId, userId, roleCode);
    }

    private boolean paperInProject(Long paperId, Long projectId) {
        if (projectId == null) {
            return false;
        }
        Long count = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        return count != null && count > 0;
    }

    private String normalize(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) : text;
    }

    private String safe(String text) {
        return text == null ? "" : text;
    }

    private record Validated(Long paperId, String paperTitle, Long chunkId, Integer pageNumber,
                             Integer paragraphIndex, String evidenceText, double score,
                             Long relationId, String evidenceType) {
    }

    /**
     * 模型输出的引用声明：只给分块编号或关系编号与证据原文，其余信息由服务端回查，
     * 不信任模型给的页码与论文编号。
     */
    public record ModelCitation(Long chunkId, Long relationId, String quote) {
    }
}
