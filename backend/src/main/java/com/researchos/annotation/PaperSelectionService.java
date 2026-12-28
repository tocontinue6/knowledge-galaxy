package com.researchos.annotation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.annotation.dto.PaperAssistRequest;
import com.researchos.annotation.dto.PaperAssistResponse;
import com.researchos.annotation.dto.SelectionKnowledgeRequest;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.knowledge.KnowledgeService;
import com.researchos.knowledge.dto.KnowledgeResponse;
import com.researchos.knowledge.dto.KnowledgeSourceInput;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperService;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.memory.dto.MemoryInjection;
import com.researchos.memory.service.MemoryContextService;
import com.researchos.model.ModelClient;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.quota.QuotaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 阅读器选中文本用例：AI 处理（解释 / 总结 / 翻译 / 追问）与保存为知识草稿。
 * 保存的知识一律 PENDING，需人工审核后才进入检索范围。
 */
@Service
public class PaperSelectionService {

    private static final Logger log = LoggerFactory.getLogger(PaperSelectionService.class);
    /** 选中文本上限，超长会让提示词过长且无实际收益 */
    private static final int MAX_SELECTED_TEXT = 4000;
    /** 来源证据只保留前 2000 字，避免知识来源表被长段落撑爆 */
    private static final int MAX_EVIDENCE_TEXT = 2000;
    private static final int TITLE_PREVIEW = 24;
    private static final Set<String> ACTIONS = Set.of("EXPLAIN", "SUMMARIZE", "TRANSLATE", "ASK");
    /** 全文提问时最多带入的原文片段数与单块字符上限，控制提示词长度 */
    private static final int MAX_FULLTEXT_CHUNKS = 6;
    private static final int MAX_CHUNK_PROMPT_CHARS = 800;
    private static final int MAX_ABSTRACT_PROMPT_CHARS = 1200;
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9]{2,}|[\\u4e00-\\u9fa5]{2,}");
    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "that", "this", "what", "how", "why", "from", "into", "about",
            "which", "does", "paper", "are", "was", "were", "has", "have", "its", "their", "they", "you",
            "your", "can", "could", "please", "explain", "summarize", "tell", "give", "more", "than",
            "then", "them", "will", "would", "should", "there", "where", "when", "been", "being", "also",
            "not", "but", "is", "of", "in", "on", "to", "an", "as", "by", "or", "be", "it"
    );

    private final ProjectAccessGuard accessGuard;
    private final PaperService paperService;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final KnowledgeService knowledgeService;
    private final ModelClient modelClient;
    private final PromptTemplates promptTemplates;
    private final AuditService auditService;
    private final QuotaService quotaService;
    private final MemoryContextService memoryContextService;

    public PaperSelectionService(ProjectAccessGuard accessGuard, PaperService paperService,
                                 ProjectPaperMapper projectPaperMapper, PaperChunkMapper paperChunkMapper,
                                 KnowledgeService knowledgeService,
                                 ModelClient modelClient, PromptTemplates promptTemplates,
                                 AuditService auditService, QuotaService quotaService,
                                 MemoryContextService memoryContextService) {
        this.accessGuard = accessGuard;
        this.paperService = paperService;
        this.projectPaperMapper = projectPaperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.knowledgeService = knowledgeService;
        this.modelClient = modelClient;
        this.promptTemplates = promptTemplates;
        this.auditService = auditService;
        this.quotaService = quotaService;
        this.memoryContextService = memoryContextService;
    }

    /**
     * 阅读器 AI 处理：同步返回纯文本结果，失败统一映射为模型调用失败。
     * ASK 且未选中文本时按论文全文提问处理：从该文献分块中检索相关片段作为上下文。
     */
    public PaperAssistResponse assist(Long paperId, Long userId, String roleCode, PaperAssistRequest request) {
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        String action = normalizeAction(request.action());
        String selectedText = request.selectedText() == null ? "" : request.selectedText().trim();
        String question = request.question() == null ? null : request.question().trim();
        boolean fullTextAsk = "ASK".equals(action) && selectedText.isEmpty();
        if (!fullTextAsk) {
            if (selectedText.isEmpty()) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "请先选中文本");
            }
            if (selectedText.length() > MAX_SELECTED_TEXT) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "选中文本不能超过 4000 个字符");
            }
        }
        if ("ASK".equals(action) && (question == null || question.isEmpty())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "追问必须填写问题");
        }
        List<PaperChunk> contextChunks = fullTextAsk ? selectRelevantChunks(paperId, question) : List.of();
        if (fullTextAsk && contextChunks.isEmpty()
                && (paper.getAbstractText() == null || paper.getAbstractText().isBlank())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该文献暂无可用的原文内容，请先完成解析");
        }
        quotaService.consume(userId, "PAPER_SELECTION_" + action, 1,
                fullTextAsk ? "阅读器全文提问" : "阅读器选中文本 AI");

        // 文档动作只注入回答与科研偏好（翻译仅注入表达偏好）；同时带上本人对该文献的阅读批注参考
        Long projectId = resolveProjectId(paperId, userId, roleCode);
        String memoryTaskType = "TRANSLATE".equals(action) ? "TRANSLATE" : "SELECTION_ASK";
        MemoryInjection memory = memoryContextService.assemble(userId, projectId, memoryTaskType);
        String annotationBlock = memoryContextService.annotationBlock(userId, paperId);
        String systemPrompt;
        String userPrompt;
        if (fullTextAsk) {
            systemPrompt = promptTemplates.paperFulltextQa();
            userPrompt = buildFullPaperPrompt(paper, contextChunks, question == null ? "" : question,
                    memory.block(), annotationBlock);
        } else {
            systemPrompt = promptTemplates.selection();
            userPrompt = buildUserPrompt(action, request.pageNumber(), selectedText, question,
                    memory.block(), annotationBlock);
        }
        ModelCallContext.open(userId, null, null, "SELECTION_ASK");
        String raw;
        try {
            raw = modelClient.complete(systemPrompt, userPrompt);
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("阅读器 AI 处理失败 paperId={} action={} fullText={} cause={}",
                    paperId, action, fullTextAsk, ex.getMessage());
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型调用失败，请稍后重试");
        } finally {
            ModelCallContext.clear();
        }
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型未返回可用结果，请稍后重试");
        }
        return new PaperAssistResponse(text);
    }

    /**
     * 全文提问上下文：按问题词元与分块的命中程度挑选相关片段，全部未命中时取开头若干块。
     */
    private List<PaperChunk> selectRelevantChunks(Long paperId, String question) {
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paperId)
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex));
        if (chunks.isEmpty()) {
            return List.of();
        }
        List<String> tokens = questionTokens(question == null ? "" : question);
        record ScoredChunk(PaperChunk chunk, int score) {
        }
        List<ScoredChunk> scored = new ArrayList<>();
        for (PaperChunk chunk : chunks) {
            String section = chunk.getSectionTitle() == null ? "" : chunk.getSectionTitle();
            String text = chunk.getChunkText() == null ? "" : chunk.getChunkText();
            String lower = (section + "\n" + text).toLowerCase(Locale.ROOT);
            int score = 0;
            for (String token : tokens) {
                if (lower.contains(token)) {
                    score += token.length() >= 4 ? 3 : 1;
                }
            }
            scored.add(new ScoredChunk(chunk, score));
        }
        scored.sort(Comparator.comparingInt(ScoredChunk::score).reversed()
                .thenComparingInt(item -> item.chunk().getChunkIndex() == null ? 0 : item.chunk().getChunkIndex()));
        return scored.stream().limit(MAX_FULLTEXT_CHUNKS).map(ScoredChunk::chunk).toList();
    }

    /** 问题词元：英文按词、中文补充二元切分，过滤常见停用词 */
    private List<String> questionTokens(String question) {
        String lower = question.toLowerCase(Locale.ROOT);
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = TOKEN_PATTERN.matcher(lower);
        while (matcher.find()) {
            String token = matcher.group();
            if (STOP_WORDS.contains(token)) {
                continue;
            }
            if (isCjk(token) && token.length() > 2) {
                for (int i = 0; i + 2 <= token.length(); i++) {
                    tokens.add(token.substring(i, i + 2));
                }
            } else {
                tokens.add(token);
            }
        }
        return new ArrayList<>(tokens);
    }

    private boolean isCjk(String token) {
        return token.codePoints().allMatch(cp -> cp >= 0x4e00 && cp <= 0x9fff);
    }

    /** 全文提问提示词：论文标题 + 摘要 + 相关原文片段（带页码与章节）+ 问题 */
    private String buildFullPaperPrompt(Paper paper, List<PaperChunk> chunks, String question,
                                        String memoryBlock, String annotationBlock) {
        StringBuilder builder = new StringBuilder();
        builder.append("论文标题：").append(paper.getTitle() == null ? "未命名文献" : paper.getTitle()).append('\n');
        String abstractText = paper.getAbstractText();
        if (abstractText != null && !abstractText.isBlank()) {
            builder.append("论文摘要：\n").append(truncate(abstractText.trim(), MAX_ABSTRACT_PROMPT_CHARS)).append('\n');
        }
        if (!chunks.isEmpty()) {
            builder.append("相关原文片段：\n");
            int index = 1;
            for (PaperChunk chunk : chunks) {
                builder.append('[').append(index++).append("] 第")
                        .append(chunk.getPageNumber() == null ? "?" : chunk.getPageNumber()).append("页");
                if (chunk.getSectionTitle() != null && !chunk.getSectionTitle().isBlank()) {
                    builder.append("｜章节：").append(chunk.getSectionTitle());
                }
                builder.append('\n').append(truncate(chunk.getChunkText(), MAX_CHUNK_PROMPT_CHARS)).append('\n');
            }
        }
        if (memoryBlock != null && !memoryBlock.isBlank()) {
            builder.append(memoryBlock).append('\n');
        }
        if (annotationBlock != null && !annotationBlock.isBlank()) {
            builder.append(annotationBlock).append('\n');
        }
        builder.append("用户问题：").append(question).append('\n');
        return builder.toString();
    }

    /**
     * 保存选中为知识：文献必须属于该项目，来源证据固定记录当前页与选中原文。
     */
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeResponse saveSelectionKnowledge(Long projectId, Long paperId, Long userId, String roleCode,
                                                    SelectionKnowledgeRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        paperService.requireAccessible(paperId, userId, roleCode);
        assertPaperInProject(paperId, projectId);

        String content = request.content() == null ? "" : request.content().trim();
        if (content.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "知识内容不能为空");
        }
        String selectedText = request.selectedText().trim();
        String title = request.title() == null || request.title().isBlank()
                ? deriveTitle(selectedText)
                : request.title().trim();

        List<KnowledgeSourceInput> sources = List.of(new KnowledgeSourceInput(paperId, null,
                request.pageNumber(), null, null, truncate(selectedText, MAX_EVIDENCE_TEXT)));
        KnowledgeResponse response = knowledgeService.createDraft(projectId, userId, roleCode, title, content,
                "CONCEPT", "READER_NOTE", sources);

        auditService.record(userId, "SELECTION_KNOWLEDGE_CREATE", "KNOWLEDGE", response.id(),
                Map.of("projectId", projectId, "paperId", paperId,
                        "pageNumber", request.pageNumber() == null ? 0 : request.pageNumber()));
        return response;
    }

    private void assertPaperInProject(Long paperId, Long projectId) {
        Long linked = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (linked == null || linked == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该文献不属于当前项目");
        }
    }

    private String normalizeAction(String action) {
        if (action == null || action.isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "操作类型不能为空");
        }
        String upper = action.trim().toUpperCase();
        if (!ACTIONS.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的操作类型：" + action);
        }
        return upper;
    }

    private String buildUserPrompt(String action, Integer pageNumber, String selectedText, String question,
                                   String memoryBlock, String annotationBlock) {
        StringBuilder builder = new StringBuilder();
        builder.append("页码：").append(pageNumber == null ? "未知" : pageNumber).append('\n');
        builder.append("处理方式：").append(action).append('\n');
        if (question != null && !question.isEmpty()) {
            builder.append("用户问题：").append(question).append('\n');
        }
        if (memoryBlock != null && !memoryBlock.isBlank()) {
            builder.append(memoryBlock).append('\n');
        }
        if (annotationBlock != null && !annotationBlock.isBlank()) {
            builder.append(annotationBlock).append('\n');
        }
        builder.append("选中文本：\n").append(selectedText);
        return builder.toString();
    }

    /** 解析当前文献所属且当前用户可访问的项目；无项目上下文时只注入全局记忆 */
    private Long resolveProjectId(Long paperId, Long userId, String roleCode) {
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L)
                .orderByAsc(ProjectPaper::getId)
                .last("LIMIT 5"));
        for (ProjectPaper link : links) {
            try {
                accessGuard.require(link.getProjectId(), userId, roleCode);
                return link.getProjectId();
            } catch (BusinessException ignored) {
                // 非本人可访问的项目跳过，避免跨项目注入记忆
            }
        }
        return null;
    }

    /** 标题兜底：取选中文本首段前 24 字，避免生成空标题 */
    private String deriveTitle(String selectedText) {
        String flat = selectedText.replaceAll("\\s+", " ").trim();
        if (flat.isEmpty()) {
            return "阅读器摘录";
        }
        return flat.length() > TITLE_PREVIEW ? flat.substring(0, TITLE_PREVIEW) : flat;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
