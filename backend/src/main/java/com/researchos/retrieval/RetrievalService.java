package com.researchos.retrieval;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeMatcher;
import com.researchos.literature.PaperService;
import com.researchos.model.EmbeddingClient;
import com.researchos.project.Project;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.project.mapper.ProjectMapper;
import com.researchos.retrieval.dto.RetrievalItem;
import com.researchos.retrieval.dto.RetrievalPreviewResponse;
import com.researchos.retrieval.embedding.EmbeddingClientResolver;
import com.researchos.retrieval.keyword.KeywordStore;
import com.researchos.retrieval.vector.VectorStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 双路召回 + 简单重排 + 上下文构建。
 * 硬规则：项目隔离由 ProjectAccessGuard 前置，chunk 查询一律经 biz_project_paper；
 * 知识侧经 KnowledgeMatcher 按相关度召回 APPROVED（PENDING/REJECTED 不参与），
 * 无向量时自动降级为纯关键词。
 */
@Service
public class RetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);
    private static final int MAX_TOP_K = 20;
    private static final int CANDIDATE_FACTOR = 3;
    private static final int CONTEXT_BUDGET = 3000;
    private static final int KNOWLEDGE_EMBED_CHARS = 2000;
    private static final double VECTOR_WEIGHT = 0.6;
    private static final double KEYWORD_WEIGHT = 0.4;

    private final ProjectAccessGuard accessGuard;
    private final EmbeddingClientResolver clientResolver;
    private final KeywordStore keywordStore;
    private final VectorStore vectorStore;
    private final KnowledgeMatcher knowledgeMatcher;
    private final PaperService paperService;
    private final ProjectMapper projectMapper;

    public RetrievalService(ProjectAccessGuard accessGuard, EmbeddingClientResolver clientResolver,
                            KeywordStore keywordStore, VectorStore vectorStore,
                            KnowledgeMatcher knowledgeMatcher, PaperService paperService,
                            ProjectMapper projectMapper) {
        this.accessGuard = accessGuard;
        this.clientResolver = clientResolver;
        this.keywordStore = keywordStore;
        this.vectorStore = vectorStore;
        this.knowledgeMatcher = knowledgeMatcher;
        this.paperService = paperService;
        this.projectMapper = projectMapper;
    }

    /**
     * 全局对话检索：范围覆盖当前用户可访问的全部文献分块与全部项目的已审核知识，
     * 不依赖具体项目或论文；管理员按全局数据范围检索。
     */
    public RetrievalPreviewResponse previewForUser(Long userId, String roleCode, String query, int topK) {
        long startedAt = System.currentTimeMillis();
        String keyword = query == null ? "" : query.trim();
        if (keyword.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "检索内容不能为空");
        }
        int limit = Math.max(1, Math.min(topK, MAX_TOP_K));
        int candidateLimit = limit * CANDIDATE_FACTOR;
        Long scopeUserId = "ADMIN".equals(roleCode) ? null : userId;
        List<String> tokens = KnowledgeMatcher.tokenize(keyword);

        Map<String, Candidate> candidates = new LinkedHashMap<>();
        for (ChunkHit hit : keywordStore.searchForUser(scopeUserId, keyword, tokens, candidateLimit)) {
            Candidate candidate = candidates.computeIfAbsent("CHUNK:" + hit.getChunkId(),
                    key -> Candidate.fromChunk(hit));
            candidate.keywordScore = Math.max(candidate.keywordScore,
                    hit.getScore() == null ? 0 : hit.getScore());
        }
        List<Long> projectIds = accessibleProjectIds(scopeUserId);
        for (KnowledgeMatcher.Match match : knowledgeMatcher.matchByProjects(projectIds, keyword, limit)) {
            KnowledgeItem item = match.item();
            Candidate candidate = Candidate.fromKnowledge(item);
            candidate.keywordScore = match.score();
            candidates.put("KNOWLEDGE:" + item.getId(), candidate);
        }

        List<RetrievalItem> items = candidates.values().stream()
                .map(candidate -> candidate.toItem(true))
                .sorted(Comparator.comparingDouble(RetrievalItem::score).reversed()
                        .thenComparing(item -> item.chunkId() == null ? Long.MAX_VALUE : item.chunkId()))
                .limit(limit)
                .toList();
        long elapsedMs = System.currentTimeMillis() - startedAt;
        return new RetrievalPreviewResponse(keyword, "KEYWORD_ONLY", true, false, limit, elapsedMs,
                items, buildContext(items));
    }

    /** 可检索的已审核知识范围：普通用户限本人项目，管理员不限项目 */
    private List<Long> accessibleProjectIds(Long scopeUserId) {
        if (scopeUserId == null) {
            return null;
        }
        return projectMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Project>()
                        .select(Project::getId)
                        .eq(Project::getUserId, scopeUserId)
                        .eq(Project::getDeleted, 0L))
                .stream()
                .map(Project::getId)
                .toList();
    }

    /**
     * 独立论文会话（未归属项目）的单篇检索：先校验论文访问权限，只在绑定的文献内召回分块，
     * 不召回项目知识、关系或其他项目文献。关键词无命中时退回该文献前若干分块，保证选区有可引用原文。
     */
    public RetrievalPreviewResponse previewForPaper(Long paperId, Long userId, String roleCode,
                                                    String query, int topK) {
        long startedAt = System.currentTimeMillis();
        paperService.requireAccessible(paperId, userId, roleCode);
        String keyword = query == null ? "" : query.trim();
        if (keyword.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "检索内容不能为空");
        }
        int limit = Math.max(1, Math.min(topK, MAX_TOP_K));
        int candidateLimit = limit * CANDIDATE_FACTOR;
        List<ChunkHit> hits;
        try {
            hits = keywordStore.searchByPaper(paperId, keyword, candidateLimit);
        } catch (RuntimeException ex) {
            log.warn("单篇全文检索不可用，回退顺序分块 paperId={} cause={}", paperId, ex.getMessage());
            hits = List.of();
        }
        if (hits.isEmpty()) {
            hits = keywordStore.chunksByPaper(paperId, candidateLimit).stream()
                    .peek(hit -> hit.setScore(0.5d))
                    .toList();
        }
        List<RetrievalItem> items = hits.stream()
                .limit(limit)
                .map(hit -> new RetrievalItem("CHUNK", hit.getPaperId(), hit.getChunkId(), null,
                        hit.getPageNumber(), hit.getSectionTitle(), null, null, hit.getChunkText(),
                        0d, hit.getScore() == null ? 0d : hit.getScore(),
                        hit.getScore() == null ? 0d : hit.getScore()))
                .toList();
        long elapsedMs = System.currentTimeMillis() - startedAt;
        return new RetrievalPreviewResponse(keyword, "KEYWORD_ONLY", true, false, limit, elapsedMs,
                items, buildContext(items));
    }

    public RetrievalPreviewResponse preview(Long projectId, Long userId, String roleCode,
                                            String query, int topK) {
        return preview(projectId, userId, roleCode, query, topK, null);
    }

    /**
     * 检索预览，可按文献收窄分块召回（选区提问只取所选文献的证据）。
     * 已审核知识仍按项目召回，用于补充上下文；引用只来自分块。
     */
    public RetrievalPreviewResponse preview(Long projectId, Long userId, String roleCode,
                                            String query, int topK, Long paperIdFilter) {
        long startedAt = System.currentTimeMillis();
        accessGuard.require(projectId, userId, roleCode);
        String keyword = query == null ? "" : query.trim();
        if (keyword.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "检索内容不能为空");
        }
        int limit = Math.max(1, Math.min(topK, MAX_TOP_K));
        int candidateLimit = limit * CANDIDATE_FACTOR;
        // 查询向量与建库向量必须同源：按用户解析其选定的向量档案；无可用向量模型时降级关键词检索
        EmbeddingClient embeddingClient = clientResolver.resolve(userId);

        boolean vectorReady = embeddingClient != null && vectorStore.hasVectors(projectId);
        float[] queryVector = null;
        if (vectorReady) {
            try {
                queryVector = embeddingClient.embed(keyword);
            } catch (RuntimeException ex) {
                // Embedding 失败不影响检索可用性，退回关键词
                log.warn("查询向量生成失败，降级为关键词检索：{}", ex.getMessage());
            }
        }
        boolean degraded = queryVector == null;

        Map<String, Candidate> candidates = new LinkedHashMap<>();
        for (ChunkHit hit : keywordStore.search(projectId, keyword, candidateLimit)) {
            if (paperIdFilter != null && !paperIdFilter.equals(hit.getPaperId())) {
                continue;
            }
            Candidate candidate = candidates.computeIfAbsent("CHUNK:" + hit.getChunkId(),
                    key -> Candidate.fromChunk(hit));
            candidate.keywordScore = Math.max(candidate.keywordScore,
                    hit.getScore() == null ? 0 : hit.getScore());
        }
        for (VectorStore.ScoredChunk hit : vectorStore.search(projectId, queryVector, candidateLimit)) {
            if (paperIdFilter != null && !paperIdFilter.equals(hit.paperId())) {
                continue;
            }
            Candidate candidate = candidates.computeIfAbsent("CHUNK:" + hit.chunkId(),
                    key -> Candidate.fromVectorHit(hit));
            candidate.vectorScore = Math.max(candidate.vectorScore, hit.score());
        }
        for (KnowledgeMatcher.Match match : knowledgeMatcher.match(projectId, keyword, limit)) {
            KnowledgeItem item = match.item();
            Candidate candidate = Candidate.fromKnowledge(item);
            candidate.keywordScore = match.score();
            candidate.vectorScore = queryVector == null || embeddingClient == null
                    ? 0 : knowledgeVector(queryVector, item, embeddingClient);
            candidates.put("KNOWLEDGE:" + item.getId(), candidate);
        }
        // 聚焦单篇文献时，关键词/向量未命中（如“总结这篇论文”这类泛问句）也补该文献前若干分块，避免误判资料不足
        if (paperIdFilter != null && candidates.values().stream()
                .noneMatch(candidate -> "CHUNK".equals(candidate.type)
                        && paperIdFilter.equals(candidate.paperId))) {
            for (ChunkHit hit : keywordStore.chunksByPaper(paperIdFilter, limit)) {
                Candidate candidate = candidates.computeIfAbsent("CHUNK:" + hit.getChunkId(),
                        key -> Candidate.fromChunk(hit));
                candidate.keywordScore = Math.max(candidate.keywordScore, 0.5d);
            }
        }

        List<RetrievalItem> items = candidates.values().stream()
                .map(candidate -> candidate.toItem(degraded))
                .sorted(Comparator.comparingDouble(RetrievalItem::score).reversed()
                        .thenComparing(item -> item.chunkId() == null ? Long.MAX_VALUE : item.chunkId()))
                .limit(limit)
                .toList();

        long elapsedMs = System.currentTimeMillis() - startedAt;
        return new RetrievalPreviewResponse(keyword, degraded ? "KEYWORD_ONLY" : "HYBRID", degraded,
                vectorReady, limit, elapsedMs, items, buildContext(items));
    }

    private double knowledgeVector(float[] queryVector, KnowledgeItem item, EmbeddingClient embeddingClient) {
        try {
            String text = (item.getTitle() == null ? "" : item.getTitle()) + "\n"
                    + (item.getContent() == null ? "" : item.getContent());
            if (text.length() > KNOWLEDGE_EMBED_CHARS) {
                text = text.substring(0, KNOWLEDGE_EMBED_CHARS);
            }
            return vectorStore.cosine(queryVector, embeddingClient.embed(text));
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    private String buildContext(List<RetrievalItem> items) {
        StringBuilder builder = new StringBuilder();
        int index = 1;
        for (RetrievalItem item : items) {
            String header = "KNOWLEDGE".equals(item.type())
                    ? "[" + index + "] 知识#" + item.knowledgeId() + " " + safe(item.title())
                    : "[" + index + "] 文献#" + item.paperId() + " 第" + item.pageNumber() + "页";
            String block = header + "\n" + safe(item.text()) + "\n\n";
            if (builder.length() + block.length() > CONTEXT_BUDGET) {
                break;
            }
            builder.append(block);
            index++;
        }
        return builder.toString().trim();
    }

    private String safe(String text) {
        return text == null ? "" : text;
    }

    private static double round(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    private static final class Candidate {

        private final String type;
        private final Long paperId;
        private final Long chunkId;
        private final Long knowledgeId;
        private final Integer pageNumber;
        private final String sectionTitle;
        private final String knowledgeType;
        private final String title;
        private final String text;
        private double vectorScore;
        private double keywordScore;

        private Candidate(String type, Long paperId, Long chunkId, Long knowledgeId, Integer pageNumber,
                          String sectionTitle, String knowledgeType, String title, String text) {
            this.type = type;
            this.paperId = paperId;
            this.chunkId = chunkId;
            this.knowledgeId = knowledgeId;
            this.pageNumber = pageNumber;
            this.sectionTitle = sectionTitle;
            this.knowledgeType = knowledgeType;
            this.title = title;
            this.text = text;
        }

        private static Candidate fromChunk(ChunkHit hit) {
            return new Candidate("CHUNK", hit.getPaperId(), hit.getChunkId(), null, hit.getPageNumber(),
                    hit.getSectionTitle(), null, null, hit.getChunkText());
        }

        private static Candidate fromVectorHit(VectorStore.ScoredChunk hit) {
            return new Candidate("CHUNK", hit.paperId(), hit.chunkId(), null, hit.pageNumber(),
                    hit.sectionTitle(), null, null, hit.chunkText());
        }

        private static Candidate fromKnowledge(KnowledgeItem item) {
            return new Candidate("KNOWLEDGE", null, null, item.getId(), null, null,
                    item.getKnowledgeType(), item.getTitle(), item.getContent());
        }

        private RetrievalItem toItem(boolean degraded) {
            double score = degraded ? keywordScore
                    : VECTOR_WEIGHT * vectorScore + KEYWORD_WEIGHT * keywordScore;
            return new RetrievalItem(type, paperId, chunkId, knowledgeId, pageNumber, sectionTitle,
                    knowledgeType, title, text, round(vectorScore), round(keywordScore), round(score));
        }
    }
}
