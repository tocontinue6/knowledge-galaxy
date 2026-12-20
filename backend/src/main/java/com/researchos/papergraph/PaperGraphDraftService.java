package com.researchos.papergraph;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelationTypes;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.PaperService;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.PromptTemplates;
import com.researchos.papergraph.PaperGraphContextBuilder.PaperContext;
import com.researchos.papergraph.PaperGraphContextBuilder.Segment;
import com.researchos.papergraph.PaperGraphContextBuilder.SourceAnchor;
import com.researchos.papergraph.PaperGraphDraftModels.EvidenceDraft;
import com.researchos.papergraph.PaperGraphDraftModels.NodeDraft;
import com.researchos.papergraph.PaperGraphDraftModels.RelationDraft;
import com.researchos.papergraph.PaperGraphSchema.BoardDefinition;
import com.researchos.papergraph.PaperGraphValidation.EvidenceMatch;
import com.researchos.papergraph.PaperGraphValidation.NodeDedupResult;
import com.researchos.papergraph.mapper.PaperGraphDraftMapper;
import com.researchos.papergraph.mapper.PaperGraphEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphRelationMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.quota.QuotaService;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 单篇论文知识图谱 AI 解析链路（《单篇研究论文知识图谱设计规范 V1.0》§7、V2.0 阶段 3）。
 *
 * <p>链路顺序：全文理解 → 四板块分别提取（背景/方法/实验/局限）→ 层级组装与单篇去重
 * → 受控六类重要语义关联 → 证据/结构校验 → 整张图谱草稿落库。</p>
 *
 * <p>约束：只面向当前目标论文；AI 草稿写入独立草稿表，不触碰人工修改与旧图谱数据；
 * 重新解析每次生成新草稿；所有模型调用走统一模型解析与调用观测，按任务与额度体系执行。</p>
 */
@Service
public class PaperGraphDraftService {

    private static final Logger log = LoggerFactory.getLogger(PaperGraphDraftService.class);

    public static final String TASK_TYPE = "PAPER_GRAPH";

    public static final String STAGE_UNDERSTAND = "UNDERSTAND";
    public static final String STAGE_EXTRACT = "EXTRACT";
    public static final String STAGE_ASSEMBLE = "ASSEMBLE";
    public static final String STAGE_RELATE = "RELATE";
    public static final String STAGE_VALIDATE = "VALIDATE";
    public static final String STAGE_COMPLETED = "COMPLETED";

    public static final String DRAFT_GENERATING = "GENERATING";
    public static final String DRAFT_READY = "DRAFT";
    public static final String DRAFT_FAILED = "FAILED";

    private static final int CONTENT_PREVIEW = 420;
    private static final int SUMMARY_PREVIEW = 160;
    private static final int EVIDENCE_PREVIEW = 180;
    private static final int MAX_SEMANTIC_RELATIONS = 24;
    private static final BigDecimal MIN_CONFIDENCE = BigDecimal.valueOf(0.6);
    private static final BigDecimal MIN_INFERRED_CONFIDENCE = BigDecimal.valueOf(0.75);

    private final ProjectAccessGuard accessGuard;
    private final PaperService paperService;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperGraphContextBuilder contextBuilder;
    private final PromptTemplates promptTemplates;
    private final TaskService taskService;
    private final EffectiveModelResolver modelResolver;
    private final QuotaService quotaService;
    private final AuditService auditService;
    private final PaperGraphDraftMapper draftMapper;
    private final PaperGraphNodeMapper nodeMapper;
    private final PaperGraphRelationMapper relationMapper;
    private final PaperGraphEvidenceMapper evidenceMapper;
    private final TransactionTemplate transactionTemplate;

    public PaperGraphDraftService(ProjectAccessGuard accessGuard, PaperService paperService,
                                  ProjectPaperMapper projectPaperMapper,
                                  PaperGraphContextBuilder contextBuilder,
                                  PromptTemplates promptTemplates, TaskService taskService,
                                  EffectiveModelResolver modelResolver, QuotaService quotaService,
                                  AuditService auditService, PaperGraphDraftMapper draftMapper,
                                  PaperGraphNodeMapper nodeMapper,
                                  PaperGraphRelationMapper relationMapper,
                                  PaperGraphEvidenceMapper evidenceMapper,
                                  PlatformTransactionManager transactionManager) {
        this.accessGuard = accessGuard;
        this.paperService = paperService;
        this.projectPaperMapper = projectPaperMapper;
        this.contextBuilder = contextBuilder;
        this.promptTemplates = promptTemplates;
        this.taskService = taskService;
        this.modelResolver = modelResolver;
        this.quotaService = quotaService;
        this.auditService = auditService;
        this.draftMapper = draftMapper;
        this.nodeMapper = nodeMapper;
        this.relationMapper = relationMapper;
        this.evidenceMapper = evidenceMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------ 任务入口

    /**
     * 发起单篇论文图谱解析任务。文献必须已解析且属于当前项目；进行中任务直接复用。
     */
    public TaskRecord requestDraft(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "文献尚未解析完成，暂不能生成知识图谱草稿");
        }
        Long linked = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (linked == null || linked == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该文献不属于当前项目");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        return taskService.createPaperGraphTask(projectId, userId, paperId, modelProfileId);
    }

    /**
     * 自动触发：论文解析完成或关联到项目后，为该论文创建单篇图谱解析任务。
     * 失败只记日志，不影响解析/关联主流程；重复触发由任务幂等去重。
     */
    public void triggerForProject(Long projectId, Long paperId, Long userId) {
        if (projectId == null || paperId == null || userId == null) {
            return;
        }
        try {
            Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
            TaskRecord task = taskService.createPaperGraphTask(projectId, userId, paperId, modelProfileId);
            log.info("自动触发单篇论文图谱解析 taskId={} projectId={} paperId={}",
                    task.getId(), projectId, paperId);
        } catch (RuntimeException ex) {
            log.warn("自动触发单篇论文图谱解析失败 projectId={} paperId={}: {}",
                    projectId, paperId, ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ 执行主链路

    public void execute(TaskRecord task) {
        Long projectId = task.getProjectId();
        Long paperId = task.getBusinessId();
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        if (projectId == null || paperId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "图谱解析任务缺少项目或文献");
        }
        PaperContext context = contextBuilder.build(paperId);
        if (context == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "目标论文不存在或已删除");
        }
        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, task.getModelProfileId());
        log.info("单篇论文图谱解析使用模型 taskId={} paperId={} profileId={} modelName={} billSource={}",
                task.getId(), paperId, model.profileId(), model.modelName(), model.billSource());

        PaperGraphDraft draft = loadOrCreateDraft(task, projectId, paperId, userId, model);
        draft.setStatus(DRAFT_GENERATING);
        draft.setErrorMessage(null);
        draftMapper.update(null, new LambdaUpdateWrapper<PaperGraphDraft>()
                .eq(PaperGraphDraft::getId, draft.getId())
                .set(PaperGraphDraft::getStatus, DRAFT_GENERATING)
                .set(PaperGraphDraft::getErrorMessage, null));

        ModelCallContextHolder.open(userId, task.getId());
        try {
            Map<String, Object> work = readWork(draft);
            if (!work.containsKey("understanding") && draft.getUnderstandingJson() != null) {
                Map<String, Object> saved = parseJsonObject(draft.getUnderstandingJson());
                if (saved != null) {
                    work.put("understanding", saved);
                }
            }
            String stage = draft.getCurrentStage();

            if (stageRank(stage) < stageRank(STAGE_UNDERSTAND)) {
                Map<String, Object> understanding = understand(context, model);
                work.put("understanding", understanding);
                saveStage(task, draft, work, STAGE_UNDERSTAND, 20, userId);
                stage = STAGE_UNDERSTAND;
            }
            Map<String, Object> understanding = asMap(work.get("understanding"));
            if (understanding == null) {
                throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "缺少全文理解结果，无法继续解析");
            }

            if (stageRank(stage) < stageRank(STAGE_EXTRACT)) {
                Map<String, List<NodeDraft>> extractions = extractBoards(context, understanding, model);
                work.put("extractions", serializeExtractions(extractions));
                saveStage(task, draft, work, STAGE_EXTRACT, 45, userId);
                stage = STAGE_EXTRACT;
            }

            if (stageRank(stage) < stageRank(STAGE_ASSEMBLE)) {
                Map<String, List<NodeDraft>> extractions = deserializeExtractions(work.get("extractions"));
                List<Map<String, Object>> issues = new ArrayList<>();
                List<NodeDraft> nodes = assemble(context, understanding, extractions, model, issues);
                work.put("nodes", serializeNodes(nodes));
                work.put("issues", issues);
                saveStage(task, draft, work, STAGE_ASSEMBLE, 65, userId);
                stage = STAGE_ASSEMBLE;
            }

            if (stageRank(stage) < stageRank(STAGE_RELATE)) {
                List<NodeDraft> nodes = deserializeNodes(work.get("nodes"));
                List<Map<String, Object>> issues = asMapList(work.get("issues"));
                List<RelationDraft> relations = relate(context, understanding, nodes, model, issues);
                work.put("relations", serializeRelations(relations));
                work.put("issues", issues);
                saveStage(task, draft, work, STAGE_RELATE, 82, userId);
                stage = STAGE_RELATE;
            }

            if (stageRank(stage) < stageRank(STAGE_COMPLETED)) {
                List<NodeDraft> nodes = deserializeNodes(work.get("nodes"));
                List<RelationDraft> relations = deserializeRelations(work.get("relations"));
                List<Map<String, Object>> issues = asMapList(work.get("issues"));
                validateAndPersist(task, draft, context, understanding, nodes, relations, issues, model, userId);
                work.put("nodes", serializeNodes(nodes));
                work.put("relations", serializeRelations(relations));
                work.put("issues", issues);
                saveStage(task, draft, work, STAGE_COMPLETED, 100, userId);
            }

            taskService.updateStage(task.getId(), STAGE_COMPLETED, 100);
            taskService.markCompleted(task.getId(), 100);
            log.info("单篇论文图谱草稿解析完成 taskId={} draftId={} paperId={}",
                    task.getId(), draft.getId(), paperId);
        } catch (RuntimeException ex) {
            markDraftFailed(draft, ex.getMessage(), userId);
            throw ex;
        } finally {
            ModelCallContextHolder.clear();
        }
    }

    // ------------------------------------------------------------------ 阶段 1：全文理解

    private Map<String, Object> understand(PaperContext context, EffectiveModelResolver.ResolvedModel model) {
        Paper paper = context.paper();
        String system = promptTemplates.paperGraphUnderstand();
        Map<String, Object> understanding;
        List<Segment> segments = context.segments();
        if (segments.size() <= 1) {
            String user = baseMeta(paper)
                    + anchorBlock(context.anchors())
                    + "正文（含物理页与章节标记）：\n" + safeSegmentText(segments)
                    + "请通读全文，输出整篇论文的全文理解 JSON。";
            understanding = callJson(model, system, user, "全文理解", 2, this::validUnderstanding, true);
        } else {
            List<String> partials = new ArrayList<>();
            for (Segment segment : segments) {
                String user = baseMeta(paper)
                        + "当前输入为论文片段（第 " + segment.index() + "/" + segment.total() + " 段，第 "
                        + segment.fromPage() + "-" + segment.toPage() + " 页）。只输出本片段的全文理解 JSON 摘要，"
                        + "未出现的板块 summary 留空字符串。\n正文：\n" + segment.text();
                Map<String, Object> partial = callJson(model, system, user, "分片全文理解", 2,
                        map -> map != null && (!map.isEmpty()), true);
                partials.add(JsonUtils.toJson(partial));
            }
            StringBuilder mergePrompt = new StringBuilder(baseMeta(paper));
            mergePrompt.append("以下是从全文 ").append(segments.size())
                    .append(" 个片段分别得到的理解结果，请合并为整篇论文的统一全文理解 JSON，不要引入输入以外的信息：\n");
            for (String partial : partials) {
                mergePrompt.append(partial).append('\n');
            }
            understanding = callJson(model, system, mergePrompt.toString(), "全文理解合并", 2,
                    this::validUnderstanding, true);
        }
        if (understanding == null) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型未返回有效的全文理解结果");
        }
        List<Map<String, Object>> anchors = new ArrayList<>();
        for (SourceAnchor anchor : context.anchors()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("kind", anchor.kind());
            item.put("label", anchor.label());
            item.put("pageNumber", anchor.pageNumber());
            item.put("section", anchor.section());
            anchors.add(item);
        }
        understanding.put("sourceAnchors", anchors);
        understanding.put("segmentCount", segments.size());
        return understanding;
    }

    private boolean validUnderstanding(Map<String, Object> map) {
        return map != null && trimToNull(map.get("overallLogic")) != null;
    }

    // ------------------------------------------------------------------ 阶段 2：四板块分别提取

    private Map<String, List<NodeDraft>> extractBoards(PaperContext context, Map<String, Object> understanding,
                                                       EffectiveModelResolver.ResolvedModel model) {
        Map<String, List<NodeDraft>> extractions = new LinkedHashMap<>();
        for (BoardDefinition board : PaperGraphSchema.boards()) {
            String system = boardPrompt(board.code());
            List<String> methodHints = PaperGraphSchema.BOARD_EXPERIMENT.equals(board.code())
                    ? methodHints(extractions.get(PaperGraphSchema.BOARD_METHOD)) : null;
            List<NodeDraft> nodes = new ArrayList<>();
            List<Segment> segments = context.segments();
            if (segments.size() <= 1) {
                nodes.addAll(extractBoardSegment(board, context, understanding, model,
                        segments.get(0), 1, 1, methodHints, ""));
            } else {
                for (Segment segment : segments) {
                    String prefix = "s" + segment.index() + "_";
                    nodes.addAll(extractBoardSegment(board, context, understanding, model,
                            segment, segment.index(), segment.total(), methodHints, prefix));
                }
            }
            extractions.put(board.code(), nodes);
        }
        return extractions;
    }

    private String boardPrompt(String board) {
        return switch (board) {
            case PaperGraphSchema.BOARD_BACKGROUND -> promptTemplates.paperGraphBackground();
            case PaperGraphSchema.BOARD_METHOD -> promptTemplates.paperGraphMethod();
            case PaperGraphSchema.BOARD_EXPERIMENT -> promptTemplates.paperGraphExperiment();
            case PaperGraphSchema.BOARD_LIMITATION -> promptTemplates.paperGraphLimitation();
            default -> throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "未知知识图谱板块：" + board);
        };
    }

    private List<NodeDraft> extractBoardSegment(BoardDefinition board, PaperContext context,
                                                Map<String, Object> understanding,
                                                EffectiveModelResolver.ResolvedModel model,
                                                Segment segment, int index, int total,
                                                List<String> methodHints, String keyPrefix) {
        BoardDefinition current = PaperGraphSchema.board(board.code());
        StringBuilder user = new StringBuilder(baseMeta(context.paper()));
        user.append("全文理解结果：\n").append(JsonUtils.toJson(understanding)).append('\n');
        if (methodHints != null && !methodHints.isEmpty()) {
            user.append("已提取的方法/模型节点清单（实验节点可通过 methodKeys 引用，不得重复创建）：\n");
            for (String hint : methodHints) {
                user.append(hint).append('\n');
            }
        }
        if (total > 1) {
            user.append("当前输入为论文片段（第 ").append(index).append('/').append(total)
                    .append(" 段，第 ").append(segment.fromPage()).append('-').append(segment.toPage())
                    .append(" 页）。只提取本片段中属于「").append(current.label())
                    .append("」板块的知识节点，key 统一加上前缀 ").append(keyPrefix)
                    .append("；不要输出片段中没有的内容。\n");
        }
        user.append(anchorBlock(context.anchors()));
        user.append("以下为当前论文正文（含物理页与章节标记），请提取「").append(current.label())
                .append("」板块节点并输出 JSON：\n").append(segment.text());

        Map<String, Object> response = callJson(model, boardPrompt(board.code()), user.toString(),
                current.label() + "提取", 2,
                map -> map != null && map.get("nodes") instanceof List<?>, true);
        boolean salvaged = response != null && Boolean.TRUE.equals(response.get("_salvaged"));
        List<Map<String, Object>> rawNodes = asMapList(response == null ? null : response.get("nodes"));
        List<NodeDraft> nodes = new ArrayList<>();
        Set<String> usedKeys = new HashSet<>();
        int order = 0;
        for (Map<String, Object> raw : rawNodes) {
            NodeDraft node = parseNode(raw, board.code(), keyPrefix, usedKeys, order++);
            if (node != null) {
                if (salvaged) {
                    node.needsConfirmation = true;
                }
                nodes.add(node);
            }
        }
        return nodes;
    }

    private NodeDraft parseNode(Map<String, Object> raw, String board, String keyPrefix,
                                Set<String> usedKeys, int sortOrder) {
        if (raw == null) {
            return null;
        }
        String title = trimToNull(raw.get("title"));
        if (title == null) {
            return null;
        }
        String summary = trimToNull(raw.get("summary"));
        String content = trimToNull(raw.get("content"));
        if (content == null) {
            content = summary == null ? title : summary;
        }
        if (summary == null) {
            summary = truncate(content, 240);
        }
        boolean needsConfirmation = toBoolean(raw.get("needsConfirmation"));
        String key = trimToNull(raw.get("key"));
        if (key == null) {
            key = board.toLowerCase(Locale.ROOT) + "_" + (sortOrder + 1);
            needsConfirmation = true;
        }
        if (keyPrefix != null && !keyPrefix.isEmpty() && !key.startsWith(keyPrefix)) {
            key = keyPrefix + key;
        }
        key = makeUniqueKey(key, usedKeys);

        String rawType = trimToNull(raw.get("knowledgeType"));
        String knowledgeType = PaperGraphSchema.normalizeKnowledgeType(board, rawType);
        if (rawType == null || !PaperGraphSchema.isValidKnowledgeType(board, rawType)) {
            needsConfirmation = true;
        }
        String claimFallback = PaperGraphSchema.BOARD_LIMITATION.equals(board)
                ? PaperGraphSchema.CLAIM_AI : PaperGraphSchema.CLAIM_AUTHOR;
        String rawClaim = trimToNull(raw.get("claimNature"));
        String claimNature = PaperGraphSchema.normalizeClaimNature(rawClaim, claimFallback);
        if (rawClaim == null) {
            needsConfirmation = true;
        }
        String methodNature = PaperGraphSchema.normalizeMethodNature(trimToNull(raw.get("methodNature")));
        if (PaperGraphSchema.requiresMethodNature(knowledgeType) && methodNature == null) {
            needsConfirmation = true;
        }
        Map<String, Object> attributes = asMap(raw.get("attributes"));
        if (attributes == null) {
            attributes = new LinkedHashMap<>();
        }
        Object rawEvidence = raw.get("evidence") != null ? raw.get("evidence") : raw.get("sources");
        List<EvidenceDraft> evidence = parseEvidenceList(rawEvidence);
        if (evidence.isEmpty()) {
            needsConfirmation = true;
        }
        if (PaperGraphSchema.BOARD_LIMITATION.equals(board) && PaperGraphSchema.CLAIM_AI.equals(claimNature)) {
            String level = PaperGraphSchema.normalizeEvidenceLevel(
                    trimToNull(attributes.get("evidenceLevel")));
            for (EvidenceDraft draft : evidence) {
                if (level == null && draft.evidenceLevel != null) {
                    level = draft.evidenceLevel;
                }
            }
            if (level != null) {
                attributes.put("evidenceLevel", level);
            } else {
                needsConfirmation = true;
            }
            boolean hasReasoning = trimToNull(attributes.get("analysisBasis")) != null
                    || evidence.stream().anyMatch(item -> item.reasoning != null && !item.reasoning.isBlank());
            if (!hasReasoning) {
                needsConfirmation = true;
            }
        }
        String parentKey = trimToNull(raw.get("parentKey"));
        if (parentKey != null && keyPrefix != null && !keyPrefix.isEmpty()
                && !parentKey.startsWith(keyPrefix)) {
            parentKey = keyPrefix + parentKey;
        }
        if (parentKey != null && parentKey.equals(key)) {
            parentKey = null;
        }

        NodeDraft node = new NodeDraft();
        node.key = key;
        node.board = board;
        node.knowledgeType = knowledgeType;
        node.title = truncate(title, 255);
        node.summary = truncate(summary, 1000);
        node.content = content;
        node.claimNature = claimNature;
        node.methodNature = methodNature;
        node.parentKey = parentKey;
        node.attributes = attributes;
        node.confidence = toConfidence(raw.get("confidence"));
        node.needsConfirmation = needsConfirmation;
        node.evidence = evidence;
        node.sortOrder = sortOrder;
        return node;
    }

    private List<String> methodHints(List<NodeDraft> methodNodes) {
        if (methodNodes == null || methodNodes.isEmpty()) {
            return List.of();
        }
        List<String> hints = new ArrayList<>();
        for (NodeDraft node : methodNodes) {
            hints.add("key=" + node.key + " | 类型=" + node.knowledgeType + " | 标题=" + node.title
                    + " | 方法性质=" + safe(node.methodNature));
        }
        return hints;
    }

    // ------------------------------------------------------------------ 阶段 3：层级组装与单篇去重

    private List<NodeDraft> assemble(PaperContext context, Map<String, Object> understanding,
                                     Map<String, List<NodeDraft>> extractions,
                                     EffectiveModelResolver.ResolvedModel model,
                                     List<Map<String, Object>> issues) {
        List<NodeDraft> flattened = new ArrayList<>();
        int mergedByTitle = 0;
        for (BoardDefinition board : PaperGraphSchema.boards()) {
            List<NodeDraft> raw = extractions.getOrDefault(board.code(), List.of());
            NodeDedupResult dedup = PaperGraphValidation.dedupeNodes(raw);
            if (!dedup.keyMapping().isEmpty()) {
                mergedByTitle += dedup.keyMapping().size();
                remapNodeReferences(dedup.nodes(), dedup.keyMapping());
            }
            flattened.addAll(dedup.nodes());
        }
        if (mergedByTitle > 0) {
            issues.add(issue("NODE", "board", "DUPLICATE_NODE",
                    "单篇论文内部去重：合并 " + mergedByTitle + " 个标题相同的节点", "KEEP"));
        }

        List<Map<String, Object>> inputNodes = new ArrayList<>();
        for (NodeDraft node : flattened) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", node.key);
            item.put("board", node.board);
            item.put("knowledgeType", node.knowledgeType);
            item.put("title", node.title);
            item.put("summary", truncate(node.summary, SUMMARY_PREVIEW));
            item.put("parentKey", node.parentKey);
            item.put("methodNature", node.methodNature);
            inputNodes.add(item);
        }
        Map<String, Object> inputPayload = new LinkedHashMap<>();
        inputPayload.put("paperTitle", context.paper().getTitle());
        inputPayload.put("understanding", understanding);
        inputPayload.put("nodes", inputNodes);
        String user = baseMeta(context.paper())
                + "已提取节点清单（只能使用以下 key，禁止新增节点）：\n"
                + JsonUtils.toJson(inputPayload)
                + "\n请输出层级组装结果 JSON。";

        Map<String, Object> response = callJson(model, promptTemplates.paperGraphAssemble(), user,
                "层级组装", 2, map -> map != null && map.get("nodes") instanceof List<?>, false);
        if (response == null) {
            issues.add(issue("NODE", "assemble", "STRUCTURE_ERROR",
                    "层级组装模型输出无效，已保留提取阶段的确定性层级", "MARK_CONFIRM"));
        } else {
            applyAssemblyResponse(flattened, response, issues);
        }

        // 层级合法性兜底：父节点必须同板块且不成环
        Map<String, NodeDraft> byKey = new LinkedHashMap<>();
        flattened.forEach(node -> byKey.put(node.key, node));
        for (NodeDraft node : flattened) {
            if (node.parentKey == null) {
                continue;
            }
            NodeDraft parent = byKey.get(node.parentKey);
            if (parent == null || !Objects.equals(parent.board, node.board)
                    || node.parentKey.equals(node.key) || createsCycle(node, byKey)) {
                node.parentKey = null;
                node.needsConfirmation = true;
                issues.add(issue("NODE", node.key, "STRUCTURE_ERROR",
                        "层级归属无效（父节点不存在、跨板块或成环），已挂回一级板块", "MARK_CONFIRM"));
            }
        }
        int order = 0;
        for (BoardDefinition board : PaperGraphSchema.boards()) {
            for (NodeDraft node : flattened) {
                if (board.code().equals(node.board)) {
                    node.sortOrder = order++;
                }
            }
        }
        return flattened;
    }

    private void applyAssemblyResponse(List<NodeDraft> nodes, Map<String, Object> response,
                                       List<Map<String, Object>> issues) {
        Map<String, NodeDraft> byKey = new LinkedHashMap<>();
        nodes.forEach(node -> byKey.put(node.key, node));
        Map<String, String> mergeMapping = new LinkedHashMap<>();
        Set<String> removed = new LinkedHashSet<>();

        for (Map<String, Object> merge : asMapList(response.get("merges"))) {
            String targetKey = trimToNull(merge.get("targetKey"));
            if (targetKey == null || !byKey.containsKey(targetKey) || removed.contains(targetKey)) {
                continue;
            }
            NodeDraft target = byKey.get(targetKey);
            for (Object sourceObj : asList(merge.get("sourceKeys"))) {
                String sourceKey = trimToNull(sourceObj);
                if (sourceKey == null || sourceKey.equals(targetKey) || removed.contains(sourceKey)) {
                    continue;
                }
                NodeDraft source = byKey.get(sourceKey);
                if (source == null || !Objects.equals(source.board, target.board)) {
                    continue;
                }
                mergeNode(target, source);
                removed.add(sourceKey);
                mergeMapping.put(sourceKey, targetKey);
            }
        }
        if (!removed.isEmpty()) {
            nodes.removeIf(node -> removed.contains(node.key));
            for (NodeDraft node : nodes) {
                if (node.parentKey != null && mergeMapping.containsKey(node.parentKey)) {
                    node.parentKey = mergeMapping.get(node.parentKey);
                }
                remapAttributes(node.attributes, mergeMapping);
            }
            issues.add(issue("NODE", "assembly", "DUPLICATE_NODE",
                    "按层级组装建议合并 " + removed.size() + " 个同板块重复节点", "KEEP"));
        }

        Map<String, NodeDraft> current = new LinkedHashMap<>();
        nodes.forEach(node -> current.put(node.key, node));
        for (Map<String, Object> item : asMapList(response.get("nodes"))) {
            String key = trimToNull(item.get("key"));
            if (key == null) {
                continue;
            }
            NodeDraft node = current.get(key);
            if (node == null) {
                continue;
            }
            String board = trimToNull(item.get("board"));
            if (board != null && !node.board.equals(PaperGraphSchema.normalizeBoard(board))) {
                continue;
            }
            if (item.containsKey("parentKey")) {
                String parentKey = trimToNull(item.get("parentKey"));
                if (parentKey == null) {
                    node.parentKey = null;
                } else if (current.containsKey(parentKey)
                        && Objects.equals(current.get(parentKey).board, node.board)
                        && !parentKey.equals(node.key)) {
                    node.parentKey = parentKey;
                }
            }
        }
    }

    private void mergeNode(NodeDraft target, NodeDraft source) {
        PaperGraphValidation.appendEvidence(target.evidence, source.evidence);
        if (target.summary == null || target.summary.isBlank()) {
            target.summary = source.summary;
        }
        if (target.content == null || target.content.isBlank()) {
            target.content = source.content;
        }
        if (target.confidence == null
                || (source.confidence != null && source.confidence.compareTo(target.confidence) > 0)) {
            target.confidence = source.confidence;
        }
        target.needsConfirmation = target.needsConfirmation || source.needsConfirmation;
        if (PaperGraphSchema.CLAIM_AI.equals(source.claimNature)) {
            target.claimNature = PaperGraphSchema.CLAIM_AI;
        }
        if (target.methodNature == null) {
            target.methodNature = source.methodNature;
        }
        for (Map.Entry<String, Object> entry : source.attributes.entrySet()) {
            target.attributes.putIfAbsent(entry.getKey(), entry.getValue());
        }
    }

    private void remapNodeReferences(List<NodeDraft> nodes, Map<String, String> mapping) {
        if (mapping.isEmpty()) {
            return;
        }
        for (NodeDraft node : nodes) {
            if (node.parentKey != null && mapping.containsKey(node.parentKey)) {
                node.parentKey = mapping.get(node.parentKey);
            }
            remapAttributes(node.attributes, mapping);
        }
    }

    private void remapAttributes(Map<String, Object> attributes, Map<String, String> mapping) {
        if (attributes == null || attributes.isEmpty() || mapping.isEmpty()) {
            return;
        }
        attributes.replaceAll((key, value) -> remapValue(value, mapping));
    }

    private Object remapValue(Object value, Map<String, String> mapping) {
        if (value instanceof String text) {
            return mapping.getOrDefault(text, text);
        }
        if (value instanceof List<?> list) {
            List<Object> remapped = new ArrayList<>();
            for (Object item : list) {
                remapped.add(remapValue(item, mapping));
            }
            return remapped;
        }
        if (value instanceof Map<?, ?> raw) {
            Map<String, Object> remapped = new LinkedHashMap<>();
            raw.forEach((key, item) -> remapped.put(String.valueOf(key), remapValue(item, mapping)));
            return remapped;
        }
        return value;
    }

    private boolean createsCycle(NodeDraft node, Map<String, NodeDraft> byKey) {
        Set<String> visited = new HashSet<>();
        NodeDraft current = node;
        while (current != null && current.parentKey != null) {
            if (!visited.add(current.key)) {
                return true;
            }
            if (current.parentKey.equals(node.key)) {
                return true;
            }
            current = byKey.get(current.parentKey);
        }
        return false;
    }

    // ------------------------------------------------------------------ 阶段 4：重要语义关联

    private List<RelationDraft> relate(PaperContext context, Map<String, Object> understanding,
                                       List<NodeDraft> nodes, EffectiveModelResolver.ResolvedModel model,
                                       List<Map<String, Object>> issues) {
        if (nodes.size() < 2) {
            return new ArrayList<>();
        }
        Map<String, NodeDraft> byKey = new LinkedHashMap<>();
        nodes.forEach(node -> byKey.put(node.key, node));

        List<Map<String, Object>> nodePayload = new ArrayList<>();
        for (NodeDraft node : nodes) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", node.key);
            item.put("board", node.board);
            item.put("knowledgeType", node.knowledgeType);
            item.put("title", node.title);
            item.put("summary", truncate(node.summary, SUMMARY_PREVIEW));
            item.put("methodNature", node.methodNature);
            if (!node.evidence.isEmpty()) {
                item.put("evidenceSnippet", truncate(node.evidence.get(0).evidenceText, EVIDENCE_PREVIEW));
            }
            nodePayload.add(item);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("paperTitle", context.paper().getTitle());
        payload.put("understanding", understanding);
        payload.put("nodes", nodePayload);
        String user = baseMeta(context.paper())
                + "已组装节点清单（只能使用以下 key）：\n"
                + JsonUtils.toJson(payload)
                + "\n请只输出受控六类重要语义关联 JSON。";
        Map<String, Object> response = callJson(model, promptTemplates.paperGraphRelations(), user,
                "重要关系识别", 2, map -> map != null && map.get("relations") instanceof List<?>, true);
        List<Map<String, Object>> rawRelations = asMapList(response == null ? null : response.get("relations"));
        List<RelationDraft> relations = new ArrayList<>();
        for (Map<String, Object> raw : rawRelations) {
            RelationDraft relation = parseRelation(raw, byKey, issues);
            if (relation != null) {
                relations.add(relation);
            }
        }
        List<RelationDraft> deduped = PaperGraphValidation.dedupeRelations(relations);
        deduped.sort((left, right) -> Double.compare(confidenceValue(right.confidence),
                confidenceValue(left.confidence)));
        if (deduped.size() > MAX_SEMANTIC_RELATIONS) {
            int dropped = deduped.size() - MAX_SEMANTIC_RELATIONS;
            issues.add(issue("RELATION", "relations", "INVALID_RELATION",
                    "语义关联数量超过上限，已保留置信度最高的 " + MAX_SEMANTIC_RELATIONS + " 条，丢弃 "
                            + dropped + " 条", "KEEP"));
            deduped = new ArrayList<>(deduped.subList(0, MAX_SEMANTIC_RELATIONS));
        }
        int index = 1;
        for (RelationDraft relation : deduped) {
            relation.key = "rel_" + index++;
        }
        return deduped;
    }

    private RelationDraft parseRelation(Map<String, Object> raw, Map<String, NodeDraft> byKey,
                                        List<Map<String, Object>> issues) {
        if (raw == null) {
            return null;
        }
        String sourceKey = trimToNull(raw.get("sourceKey"));
        String targetKey = trimToNull(raw.get("targetKey"));
        if (sourceKey == null || targetKey == null || sourceKey.equals(targetKey)
                || !byKey.containsKey(sourceKey) || !byKey.containsKey(targetKey)) {
            issues.add(issue("RELATION", null, "INVALID_RELATION", "关系端点无效或指向不存在节点，已忽略", "DROP"));
            return null;
        }
        String rawType = trimToNull(raw.get("relationType"));
        String relationType = KnowledgeRelationTypes.normalizeSemantic(rawType);
        if (relationType == null) {
            issues.add(issue("RELATION", null, "INVALID_RELATION",
                    "关系类型不在受控六类范围内（" + safe(rawType) + "），已忽略", "DROP"));
            return null;
        }
        boolean needsConfirmation = toBoolean(raw.get("needsConfirmation"));
        String description = trimToNull(raw.get("description"));
        if (description == null) {
            description = KnowledgeRelationTypes.labelOf(relationType, KnowledgeRelationTypes.MODEL_CONTROLLED)
                    + "（模型未提供关系说明，需人工确认）";
            needsConfirmation = true;
        }
        List<EvidenceDraft> evidence = parseEvidenceList(raw.get("evidence"));
        if (evidence.isEmpty()) {
            issues.add(issue("RELATION", null, "MISSING_EVIDENCE",
                    "语义关联缺少原文证据，已按「无证据不创建」忽略", "DROP"));
            return null;
        }
        BigDecimal confidence = toConfidence(raw.get("confidence"));
        String evidenceNature = PaperGraphSchema.normalizeEvidenceNature(trimToNull(raw.get("evidenceNature")));
        if (evidenceNature == null && evidence.get(0).evidenceNature != null) {
            evidenceNature = evidence.get(0).evidenceNature;
        }
        if (PaperGraphSchema.EVIDENCE_INFERRED.equals(evidenceNature)
                && confidence != null && confidence.compareTo(MIN_INFERRED_CONFIDENCE) < 0) {
            return null;
        }
        if (confidence != null && confidence.compareTo(MIN_CONFIDENCE) < 0) {
            return null;
        }
        if (evidenceNature == null) {
            evidenceNature = PaperGraphSchema.EVIDENCE_DIRECT;
            needsConfirmation = true;
        }
        if (PaperGraphSchema.EVIDENCE_INFERRED.equals(evidenceNature)
                && evidence.stream().noneMatch(item -> item.reasoning != null && !item.reasoning.isBlank())) {
            needsConfirmation = true;
        }

        RelationDraft relation = new RelationDraft();
        relation.sourceKey = sourceKey;
        relation.targetKey = targetKey;
        relation.relationType = relationType;
        relation.description = truncate(description, 1000);
        relation.evidenceNature = evidenceNature;
        relation.confidence = confidence;
        relation.needsConfirmation = needsConfirmation;
        relation.evidence = evidence;
        return relation;
    }

    // ------------------------------------------------------------------ 阶段 5：证据/结构校验与落库

    private void validateAndPersist(TaskRecord task, PaperGraphDraft draft, PaperContext context,
                                    Map<String, Object> understanding, List<NodeDraft> nodes,
                                    List<RelationDraft> relations, List<Map<String, Object>> issues,
                                    EffectiveModelResolver.ResolvedModel model, Long userId) {
        List<PaperGraphValidation.ChunkRef> chunkRefs = context.chunkRefs();
        List<PaperGraphValidation.PageRef> pageRefs = context.pageRefs();

        List<NodeDraft> validNodes = new ArrayList<>();
        for (NodeDraft node : nodes) {
            if (node.title == null || node.title.isBlank()) {
                issues.add(issue("NODE", node.key, "MISSING_FIELD", "节点缺少标题，已丢弃", "DROP"));
                continue;
            }
            if (node.content == null || node.content.isBlank()) {
                node.content = node.summary == null || node.summary.isBlank() ? node.title : node.summary;
                node.needsConfirmation = true;
                issues.add(issue("NODE", node.key, "MISSING_FIELD", "节点缺少内容，已用摘要补齐并标记待确认",
                        "MARK_CONFIRM"));
            }
            if (!PaperGraphSchema.isValidKnowledgeType(node.board, node.knowledgeType)) {
                node.knowledgeType = PaperGraphSchema.normalizeKnowledgeType(node.board, node.knowledgeType);
                node.needsConfirmation = true;
                issues.add(issue("NODE", node.key, "MISSING_FIELD", "知识类型不符合板块约束，已回落默认类型并标记待确认",
                        "MARK_CONFIRM"));
            }
            if (!PaperGraphSchema.isMethodNature(node.methodNature)
                    && PaperGraphSchema.requiresMethodNature(node.knowledgeType)) {
                node.methodNature = null;
                node.needsConfirmation = true;
                issues.add(issue("NODE", node.key, "MISSING_FIELD", "方法类节点缺少方法性质，需人工确认",
                        "MARK_CONFIRM"));
            }
            validateNodeEvidence(node, chunkRefs, pageRefs, issues);
            validNodes.add(node);
        }

        Map<String, NodeDraft> nodeByKey = new LinkedHashMap<>();
        validNodes.forEach(node -> nodeByKey.put(node.key, node));
        for (NodeDraft node : validNodes) {
            validateAttributeReferences(node, nodeByKey, issues);
        }
        List<RelationDraft> validRelations = new ArrayList<>();
        for (RelationDraft relation : relations) {
            if (relation.sourceKey == null || relation.targetKey == null
                    || relation.sourceKey.equals(relation.targetKey)
                    || !nodeByKey.containsKey(relation.sourceKey)
                    || !nodeByKey.containsKey(relation.targetKey)) {
                issues.add(issue("RELATION", relation.key, "INVALID_RELATION", "关系端点无效，已丢弃", "DROP"));
                continue;
            }
            if (!KnowledgeRelationTypes.isControlledSemantic(relation.relationType)) {
                issues.add(issue("RELATION", relation.key, "INVALID_RELATION",
                        "关系类型不在受控六类范围内，已丢弃", "DROP"));
                continue;
            }
            validateRelationEvidence(relation, chunkRefs, pageRefs, issues);
            if (relation.evidence.isEmpty()) {
                issues.add(issue("RELATION", relation.key, "MISSING_EVIDENCE",
                        "关系证据无法在原文中核对，按「没有证据的关系不创建」丢弃", "DROP"));
                continue;
            }
            if (PaperGraphSchema.EVIDENCE_INFERRED.equals(relation.evidenceNature)
                    && relation.evidence.stream().noneMatch(item -> item.reasoning != null && !item.reasoning.isBlank())) {
                relation.needsConfirmation = true;
                issues.add(issue("RELATION", relation.key, "MISSING_FIELD",
                        "推理证据缺少推理依据，已标记待确认", "MARK_CONFIRM"));
            }
            if (relation.description == null || relation.description.isBlank()) {
                relation.description = KnowledgeRelationTypes.labelOf(relation.relationType,
                        KnowledgeRelationTypes.MODEL_CONTROLLED);
                relation.needsConfirmation = true;
            }
            validRelations.add(relation);
        }

        // 模型证据/结构校验（失败不阻塞已通过确定性校验的草稿落库）
        Map<String, Object> validationReport = runModelValidation(context, understanding, validNodes,
                validRelations, model, issues);
        applyModelValidationIssues(validationReport, validNodes, validRelations, issues);
        validationReport.put("issues", issues);
        boolean draftClean = validNodes.stream().noneMatch(node -> node.needsConfirmation)
                && validRelations.stream().noneMatch(relation -> relation.needsConfirmation);
        validationReport.put("valid", draftClean);
        validationReport.put("summary", validationReport.getOrDefault("summary",
                "已执行确定性证据/结构校验" + (validationReport.containsKey("modelChecked")
                        ? "与模型校验" : "")));

        int nodeCount = validNodes.size();
        int relationCount = validRelations.size();
        int[] evidenceCount = new int[]{0};
        transactionTemplate.execute(tx -> {
            persistDraft(task, draft, context, understanding, validNodes, validRelations,
                    validationReport, userId, evidenceCount);
            quotaService.consume(userId, "PAPER_GRAPH_DRAFT", 1, "AI 生成单篇论文知识图谱草稿");
            return null;
        });

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("draftId", draft.getId());
        detail.put("paperId", draft.getPaperId());
        detail.put("nodeCount", nodeCount);
        detail.put("relationCount", relationCount);
        detail.put("evidenceCount", evidenceCount[0]);
        auditService.record(userId, "PAPER_GRAPH_DRAFT", "PROJECT", draft.getProjectId(), detail);
    }

    private void validateNodeEvidence(NodeDraft node, List<PaperGraphValidation.ChunkRef> chunkRefs,
                                      List<PaperGraphValidation.PageRef> pageRefs,
                                      List<Map<String, Object>> issues) {
        if (node.evidence.isEmpty()) {
            node.needsConfirmation = true;
            issues.add(issue("NODE", node.key, "MISSING_EVIDENCE", "节点缺少原文证据，已标记待确认",
                    "MARK_CONFIRM"));
            return;
        }
        boolean anyMatched = false;
        boolean anyDirectMatched = false;
        boolean anyReasoning = false;
        boolean anyEvidenceLevel = false;
        for (EvidenceDraft evidence : node.evidence) {
            if (evidence.evidenceNature == null) {
                evidence.evidenceNature = PaperGraphSchema.EVIDENCE_DIRECT;
                evidence.needsConfirmation = true;
            }
            if (evidence.reasoning != null && !evidence.reasoning.isBlank()) {
                anyReasoning = true;
            }
            if (evidence.evidenceLevel != null) {
                anyEvidenceLevel = true;
            }
            if (PaperGraphSchema.EVIDENCE_INFERRED.equals(evidence.evidenceNature)
                    && (evidence.reasoning == null || evidence.reasoning.isBlank())) {
                evidence.needsConfirmation = true;
                node.needsConfirmation = true;
                issues.add(issue("NODE", node.key, "MISSING_FIELD",
                        "推理证据缺少推理依据，已标记待确认", "MARK_CONFIRM"));
            }
            verifyEvidence(evidence, chunkRefs, pageRefs);
            if (evidence.chunkId != null || evidence.pageNumber != null) {
                anyMatched = true;
                if (PaperGraphSchema.EVIDENCE_DIRECT.equals(evidence.evidenceNature)) {
                    anyDirectMatched = true;
                }
            } else {
                evidence.needsConfirmation = true;
                node.needsConfirmation = true;
            }
        }
        if (!anyMatched) {
            node.needsConfirmation = true;
            issues.add(issue("NODE", node.key, "MISSING_EVIDENCE",
                    "节点证据未能在原文中核对，保留内容但标记待确认", "MARK_CONFIRM"));
        }
        if (PaperGraphSchema.BOARD_LIMITATION.equals(node.board)) {
            if (PaperGraphSchema.CLAIM_AUTHOR.equals(node.claimNature)) {
                if (!anyDirectMatched) {
                    node.needsConfirmation = true;
                    issues.add(issue("NODE", node.key, "MISSING_EVIDENCE",
                            "作者明确指出的局限缺少可直接核对的原文证据，已标记待确认", "MARK_CONFIRM"));
                }
            } else if (PaperGraphSchema.CLAIM_AI.equals(node.claimNature)) {
                String level = PaperGraphSchema.normalizeEvidenceLevel(
                        trimToNull(node.attributes.get("evidenceLevel")));
                if (level == null) {
                    for (EvidenceDraft evidence : node.evidence) {
                        if (evidence.evidenceLevel != null) {
                            level = evidence.evidenceLevel;
                            break;
                        }
                    }
                }
                if (level != null) {
                    node.attributes.put("evidenceLevel", level);
                } else {
                    node.needsConfirmation = true;
                    issues.add(issue("NODE", node.key, "MISSING_FIELD",
                            "AI 分析局限缺少证据程度（SUPPORTED / TO_VERIFY），已标记待确认", "MARK_CONFIRM"));
                }
                boolean basis = trimToNull(node.attributes.get("analysisBasis")) != null || anyReasoning;
                if (!basis) {
                    node.needsConfirmation = true;
                    issues.add(issue("NODE", node.key, "MISSING_FIELD",
                            "AI 分析局限缺少分析依据，已标记待确认", "MARK_CONFIRM"));
                }
                if (!anyEvidenceLevel && level == null) {
                    node.needsConfirmation = true;
                }
            }
        }
    }

    private void validateAttributeReferences(NodeDraft node, Map<String, NodeDraft> nodeByKey,
                                             List<Map<String, Object>> issues) {
        if (node.attributes == null || node.attributes.isEmpty()) {
            return;
        }
        boolean broken = false;
        for (Map<String, Object> step : asMapList(node.attributes.get("composition"))) {
            broken |= hasBrokenReference(step.get("moduleKey"), nodeByKey, node.board);
        }
        for (Map<String, Object> step : asMapList(node.attributes.get("workflow"))) {
            broken |= hasBrokenReference(step.get("moduleKey"), nodeByKey, node.board);
        }
        for (String field : List.of("datasetKeys", "metricKeys", "methodKeys")) {
            for (Object item : asList(node.attributes.get(field))) {
                broken |= hasBrokenReference(item, nodeByKey, null);
            }
        }
        if (broken) {
            node.needsConfirmation = true;
            issues.add(issue("NODE", node.key, "STRUCTURE_ERROR",
                    "节点内部结构引用了不存在的知识节点 key，已标记待确认", "MARK_CONFIRM"));
        }
    }

    private boolean hasBrokenReference(Object keyValue, Map<String, NodeDraft> nodeByKey, String expectedBoard) {
        String key = trimToNull(keyValue);
        if (key == null) {
            return false;
        }
        NodeDraft target = nodeByKey.get(key);
        if (target == null) {
            return true;
        }
        return expectedBoard != null && !expectedBoard.equals(target.board);
    }

    private void validateRelationEvidence(RelationDraft relation,
                                          List<PaperGraphValidation.ChunkRef> chunkRefs,
                                          List<PaperGraphValidation.PageRef> pageRefs,
                                          List<Map<String, Object>> issues) {
        List<EvidenceDraft> kept = new ArrayList<>();
        for (EvidenceDraft evidence : relation.evidence) {
            if (evidence.evidenceNature == null) {
                evidence.evidenceNature = PaperGraphSchema.EVIDENCE_DIRECT;
                evidence.needsConfirmation = true;
            }
            if (PaperGraphSchema.EVIDENCE_INFERRED.equals(evidence.evidenceNature)
                    && (evidence.reasoning == null || evidence.reasoning.isBlank())) {
                evidence.needsConfirmation = true;
                relation.needsConfirmation = true;
            }
            verifyEvidence(evidence, chunkRefs, pageRefs);
            if (evidence.chunkId != null || evidence.pageNumber != null) {
                kept.add(evidence);
            } else {
                evidence.needsConfirmation = true;
                issues.add(issue("RELATION", relation.key, "MISSING_EVIDENCE",
                        "关系证据未能在原文中核对，该条证据不保留", "MARK_CONFIRM"));
            }
        }
        relation.evidence = kept;
        if (!kept.isEmpty()) {
            boolean allInferred = kept.stream()
                    .allMatch(item -> PaperGraphSchema.EVIDENCE_INFERRED.equals(item.evidenceNature));
            if (PaperGraphSchema.EVIDENCE_INFERRED.equals(relation.evidenceNature) && !allInferred) {
                relation.evidenceNature = PaperGraphSchema.EVIDENCE_DIRECT;
            }
        }
    }

    private void verifyEvidence(EvidenceDraft evidence, List<PaperGraphValidation.ChunkRef> chunkRefs,
                                List<PaperGraphValidation.PageRef> pageRefs) {
        if (evidence.evidenceText == null || evidence.evidenceText.isBlank()) {
            evidence.chunkId = null;
            evidence.pageNumber = null;
            evidence.needsConfirmation = true;
            return;
        }
        EvidenceMatch match = PaperGraphValidation.matchEvidence(evidence.evidenceText, chunkRefs, pageRefs);
        if (match == null) {
            evidence.chunkId = null;
            evidence.pageNumber = null;
            evidence.needsConfirmation = true;
            return;
        }
        evidence.chunkId = match.chunkId();
        evidence.pageNumber = match.pageNumber();
        if (match.section() != null && !match.section().isBlank()) {
            evidence.section = truncate(match.section(), 255);
        } else if (evidence.section != null) {
            evidence.section = truncate(evidence.section, 255);
        }
    }

    private Map<String, Object> runModelValidation(PaperContext context, Map<String, Object> understanding,
                                                   List<NodeDraft> nodes, List<RelationDraft> relations,
                                                   EffectiveModelResolver.ResolvedModel model,
                                                   List<Map<String, Object>> issues) {
        Map<String, Object> report = new LinkedHashMap<>();
        List<Map<String, Object>> nodePayload = new ArrayList<>();
        for (NodeDraft node : nodes) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", node.key);
            item.put("board", node.board);
            item.put("knowledgeType", node.knowledgeType);
            item.put("title", node.title);
            item.put("summary", truncate(node.summary, SUMMARY_PREVIEW));
            item.put("content", truncate(node.content, CONTENT_PREVIEW));
            item.put("claimNature", node.claimNature);
            item.put("methodNature", node.methodNature);
            item.put("needsConfirmation", node.needsConfirmation);
            item.put("evidence", serializeEvidenceForPrompt(node.evidence));
            nodePayload.add(item);
        }
        List<Map<String, Object>> relationPayload = new ArrayList<>();
        for (RelationDraft relation : relations) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("relationKey", relation.key);
            item.put("sourceKey", relation.sourceKey);
            item.put("targetKey", relation.targetKey);
            item.put("relationType", relation.relationType);
            item.put("description", truncate(relation.description, 300));
            item.put("evidenceNature", relation.evidenceNature);
            item.put("confidence", relation.confidence);
            item.put("evidence", serializeEvidenceForPrompt(relation.evidence));
            relationPayload.add(item);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("paperTitle", context.paper().getTitle());
        payload.put("understanding", understanding);
        payload.put("nodes", nodePayload);
        payload.put("relations", relationPayload);
        String user = baseMeta(context.paper()) + "待校验草稿 JSON：\n" + JsonUtils.toJson(payload)
                + "\n请输出证据/结构校验报告 JSON。";
        try {
            Map<String, Object> response = callJson(model, promptTemplates.paperGraphValidate(), user,
                    "证据/结构校验", 2, map -> map != null && map.get("issues") instanceof List<?>, false);
            if (response == null) {
                report.put("modelChecked", false);
                issues.add(issue("NODE", "validation", "MISSING_FIELD",
                        "模型证据/结构校验未返回有效报告，已仅保留确定性校验结果", "KEEP"));
                return report;
            }
            report.put("modelChecked", true);
            report.put("modelValid", toBoolean(response.get("valid")));
            report.put("modelSummary", trimToNull(response.get("summary")));
            report.put("modelIssues", asMapList(response.get("issues")));
        } catch (RuntimeException ex) {
            log.warn("模型证据/结构校验失败，保留确定性校验结果：{}", ex.getMessage());
            report.put("modelChecked", false);
            issues.add(issue("NODE", "validation", "MISSING_FIELD",
                    "模型证据/结构校验调用失败，已仅保留确定性校验结果", "KEEP"));
        }
        return report;
    }

    private List<Map<String, Object>> serializeEvidenceForPrompt(List<EvidenceDraft> evidence) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (EvidenceDraft item : evidence) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("evidenceNature", item.evidenceNature);
            map.put("sourceKind", item.sourceKind);
            map.put("pageNumber", item.pageNumber);
            map.put("section", item.section);
            map.put("evidenceText", truncate(item.evidenceText, EVIDENCE_PREVIEW));
            map.put("reasoning", item.reasoning);
            map.put("evidenceLevel", item.evidenceLevel);
            map.put("needsConfirmation", item.needsConfirmation);
            result.add(map);
        }
        return result;
    }

    private void applyModelValidationIssues(Map<String, Object> report, List<NodeDraft> nodes,
                                            List<RelationDraft> relations,
                                            List<Map<String, Object>> issues) {
        List<Map<String, Object>> modelIssues = asMapList(report.get("modelIssues"));
        if (modelIssues.isEmpty()) {
            return;
        }
        Map<String, NodeDraft> nodeByKey = new LinkedHashMap<>();
        nodes.forEach(node -> nodeByKey.put(node.key, node));
        Map<String, RelationDraft> relationByKey = new LinkedHashMap<>();
        relations.forEach(relation -> relationByKey.put(relation.key, relation));
        Set<String> dropRelations = new LinkedHashSet<>();
        for (Map<String, Object> issue : modelIssues) {
            String targetType = trimToNull(issue.get("targetType"));
            String targetKey = trimToNull(issue.get("targetKey"));
            String issueType = trimToNull(issue.get("issueType"));
            String message = trimToNull(issue.get("message"));
            String suggestion = trimToNull(issue.get("suggestion"));
            issues.add(issue(targetType == null ? "NODE" : targetType, targetKey,
                    issueType == null ? "STRUCTURE_ERROR" : issueType,
                    message == null ? "模型校验标记问题" : message,
                    suggestion == null ? "MARK_CONFIRM" : suggestion));
            if (targetType == null || targetKey == null) {
                continue;
            }
            if ("RELATION".equalsIgnoreCase(targetType)) {
                RelationDraft relation = relationByKey.get(targetKey);
                if (relation == null) {
                    continue;
                }
                if ("DROP".equalsIgnoreCase(suggestion)
                        || "INVALID_RELATION".equalsIgnoreCase(issueType)
                        || "FABRICATED".equalsIgnoreCase(issueType)) {
                    dropRelations.add(relation.key);
                } else {
                    relation.needsConfirmation = true;
                }
            } else if ("NODE".equalsIgnoreCase(targetType)) {
                NodeDraft node = nodeByKey.get(targetKey);
                if (node != null) {
                    node.needsConfirmation = true;
                }
            }
        }
        if (!dropRelations.isEmpty()) {
            relations.removeIf(relation -> dropRelations.contains(relation.key));
        }
    }

    // ------------------------------------------------------------------ 落库

    private void persistDraft(TaskRecord task, PaperGraphDraft draft, PaperContext context,
                              Map<String, Object> understanding, List<NodeDraft> nodes,
                              List<RelationDraft> relations, Map<String, Object> validationReport,
                              Long userId, int[] evidenceCount) {
        Paper paper = context.paper();
        PaperGraphNode root = new PaperGraphNode();
        root.setDraftId(draft.getId());
        root.setProjectId(draft.getProjectId());
        root.setPaperId(draft.getPaperId());
        root.setKnowledgeType(PaperGraphSchema.TYPE_PAPER);
        root.setTitle(truncate(paper.getTitle() == null || paper.getTitle().isBlank()
                ? "未命名论文" : paper.getTitle(), 255));
        String overall = trimToNull(understanding.get("overallLogic"));
        root.setSummary(truncate(overall == null ? safe(paper.getAbstractText()) : overall, 1000));
        root.setContent(overall == null ? safe(paper.getAbstractText()) : overall);
        root.setClaimNature(PaperGraphSchema.CLAIM_AUTHOR);
        Map<String, Object> paperAttributes = new LinkedHashMap<>();
        paperAttributes.put("paperId", paper.getId());
        paperAttributes.put("authors", paper.getAuthors());
        paperAttributes.put("publicationYear", paper.getPublicationYear());
        paperAttributes.put("journal", paper.getJournal());
        paperAttributes.put("doi", paper.getDoi());
        root.setAttributesJson(JsonUtils.toJson(paperAttributes));
        root.setConfidence(BigDecimal.ONE);
        root.setNeedsConfirmation(0);
        root.setSortOrder(0);
        root.setCreatedBy(userId);
        root.setUpdatedBy(userId);
        nodeMapper.insert(root);

        Map<String, Long> boardNodeIds = new LinkedHashMap<>();
        int boardOrder = 1;
        for (BoardDefinition board : PaperGraphSchema.boards()) {
            PaperGraphNode boardNode = new PaperGraphNode();
            boardNode.setDraftId(draft.getId());
            boardNode.setProjectId(draft.getProjectId());
            boardNode.setPaperId(draft.getPaperId());
            boardNode.setParentId(root.getId());
            boardNode.setBoard(board.code());
            boardNode.setKnowledgeType(PaperGraphSchema.TYPE_BOARD);
            boardNode.setTitle(board.label());
            boardNode.setSummary(truncate(board.description(), 1000));
            String boardSummary = boardSummary(understanding, board.code());
            boardNode.setContent(boardSummary == null ? board.description() : boardSummary);
            boardNode.setClaimNature(PaperGraphSchema.CLAIM_AUTHOR);
            Map<String, Object> attrs = new LinkedHashMap<>();
            attrs.put("label", board.label());
            attrs.put("description", board.description());
            boardNode.setAttributesJson(JsonUtils.toJson(attrs));
            boardNode.setConfidence(BigDecimal.ONE);
            boardNode.setNeedsConfirmation(0);
            boardNode.setSortOrder(boardOrder++);
            boardNode.setCreatedBy(userId);
            boardNode.setUpdatedBy(userId);
            nodeMapper.insert(boardNode);
            boardNodeIds.put(board.code(), boardNode.getId());
            insertHierarchyRelation(draft, root.getId(), boardNode.getId(), "", userId);
        }

        Map<String, Long> nodeIds = new LinkedHashMap<>();
        for (NodeDraft node : nodes) {
            PaperGraphNode entity = new PaperGraphNode();
            entity.setDraftId(draft.getId());
            entity.setProjectId(draft.getProjectId());
            entity.setPaperId(draft.getPaperId());
            entity.setBoard(node.board);
            entity.setKnowledgeType(node.knowledgeType);
            entity.setTitle(truncate(node.title, 255));
            entity.setSummary(truncate(node.summary, 1000));
            entity.setContent(node.content);
            entity.setClaimNature(PaperGraphSchema.isClaimNature(node.claimNature)
                    ? node.claimNature : PaperGraphSchema.CLAIM_AUTHOR);
            entity.setMethodNature(node.methodNature);
            if (!node.attributes.isEmpty()) {
                entity.setAttributesJson(JsonUtils.toJson(node.attributes));
            }
            entity.setConfidence(node.confidence);
            entity.setNeedsConfirmation(node.needsConfirmation ? 1 : 0);
            entity.setSortOrder(node.sortOrder);
            entity.setCreatedBy(userId);
            entity.setUpdatedBy(userId);
            nodeMapper.insert(entity);
            nodeIds.put(node.key, entity.getId());
            for (EvidenceDraft evidence : node.evidence) {
                insertEvidence(draft, entity.getId(), null, evidence, userId);
                evidenceCount[0]++;
            }
        }
        for (NodeDraft node : nodes) {
            Long id = nodeIds.get(node.key);
            if (id == null) {
                continue;
            }
            Long parentId = node.parentKey != null && nodeIds.containsKey(node.parentKey)
                    ? nodeIds.get(node.parentKey) : boardNodeIds.get(node.board);
            if (parentId == null) {
                parentId = root.getId();
            }
            PaperGraphNode patch = new PaperGraphNode();
            patch.setId(id);
            patch.setParentId(parentId);
            nodeMapper.updateById(patch);
            insertHierarchyRelation(draft, parentId, id, "", userId);
        }
        for (RelationDraft relation : relations) {
            Long sourceId = nodeIds.get(relation.sourceKey);
            Long targetId = nodeIds.get(relation.targetKey);
            if (sourceId == null || targetId == null || sourceId.equals(targetId)) {
                continue;
            }
            PaperGraphRelation entity = new PaperGraphRelation();
            entity.setDraftId(draft.getId());
            entity.setProjectId(draft.getProjectId());
            entity.setPaperId(draft.getPaperId());
            entity.setSourceNodeId(sourceId);
            entity.setTargetNodeId(targetId);
            entity.setRelationKind(KnowledgeRelationTypes.Category.SEMANTIC.name());
            entity.setRelationType(relation.relationType);
            entity.setLabel(KnowledgeRelationTypes.labelOf(relation.relationType,
                    KnowledgeRelationTypes.MODEL_CONTROLLED));
            entity.setDescription(truncate(relation.description, 1000));
            entity.setEvidenceNature(relation.evidenceNature);
            entity.setConfidence(relation.confidence);
            entity.setNeedsConfirmation(relation.needsConfirmation ? 1 : 0);
            entity.setCreatedBy(userId);
            entity.setUpdatedBy(userId);
            relationMapper.insert(entity);
            for (EvidenceDraft evidence : relation.evidence) {
                insertEvidence(draft, null, entity.getId(), evidence, userId);
                evidenceCount[0]++;
            }
        }

        PaperGraphDraft patch = new PaperGraphDraft();
        patch.setId(draft.getId());
        patch.setStatus(DRAFT_READY);
        patch.setCurrentStage(STAGE_COMPLETED);
        patch.setValidationJson(JsonUtils.toJson(validationReport));
        patch.setErrorMessage(null);
        patch.setUpdatedBy(userId);
        draftMapper.updateById(patch);
        draft.setStatus(DRAFT_READY);
        draft.setCurrentStage(STAGE_COMPLETED);
        draft.setValidationJson(patch.getValidationJson());
    }

    private void insertHierarchyRelation(PaperGraphDraft draft, Long sourceId, Long targetId,
                                         String description, Long userId) {
        PaperGraphRelation relation = new PaperGraphRelation();
        relation.setDraftId(draft.getId());
        relation.setProjectId(draft.getProjectId());
        relation.setPaperId(draft.getPaperId());
        relation.setSourceNodeId(sourceId);
        relation.setTargetNodeId(targetId);
        relation.setRelationKind(KnowledgeRelationTypes.Category.HIERARCHY.name());
        relation.setRelationType(KnowledgeRelationTypes.HIERARCHY_CODE);
        relation.setLabel(KnowledgeRelationTypes.HIERARCHY.label());
        relation.setDescription(description);
        relation.setNeedsConfirmation(0);
        relation.setCreatedBy(userId);
        relation.setUpdatedBy(userId);
        relationMapper.insert(relation);
    }

    private void insertEvidence(PaperGraphDraft draft, Long nodeId, Long relationId,
                                EvidenceDraft draftEvidence, Long userId) {
        PaperGraphEvidence evidence = new PaperGraphEvidence();
        evidence.setDraftId(draft.getId());
        evidence.setProjectId(draft.getProjectId());
        evidence.setPaperId(draft.getPaperId());
        evidence.setNodeId(nodeId);
        evidence.setRelationId(relationId);
        evidence.setEvidenceNature(PaperGraphSchema.isEvidenceNature(draftEvidence.evidenceNature)
                ? draftEvidence.evidenceNature : PaperGraphSchema.EVIDENCE_DIRECT);
        evidence.setSourceKind(PaperGraphSchema.normalizeSourceKind(draftEvidence.sourceKind));
        evidence.setChunkId(draftEvidence.chunkId);
        evidence.setPageNumber(draftEvidence.pageNumber);
        evidence.setSection(truncate(draftEvidence.section, 255));
        evidence.setEvidenceText(truncate(draftEvidence.evidenceText, 4000));
        evidence.setReasoning(truncate(draftEvidence.reasoning, 4000));
        evidence.setEvidenceLevel(PaperGraphSchema.normalizeEvidenceLevel(draftEvidence.evidenceLevel));
        evidence.setNeedsConfirmation(draftEvidence.needsConfirmation ? 1 : 0);
        evidenceMapper.insert(evidence);
    }

    private String boardSummary(Map<String, Object> understanding, String board) {
        String key = switch (board) {
            case PaperGraphSchema.BOARD_BACKGROUND -> "backgroundSummary";
            case PaperGraphSchema.BOARD_METHOD -> "methodSummary";
            case PaperGraphSchema.BOARD_EXPERIMENT -> "experimentSummary";
            case PaperGraphSchema.BOARD_LIMITATION -> "limitationSummary";
            default -> null;
        };
        return key == null ? null : trimToNull(understanding.get(key));
    }

    // ------------------------------------------------------------------ 草稿与阶段持久化

    private PaperGraphDraft loadOrCreateDraft(TaskRecord task, Long projectId, Long paperId,
                                              Long userId, EffectiveModelResolver.ResolvedModel model) {
        List<PaperGraphDraft> existing = draftMapper.selectList(new LambdaQueryWrapper<PaperGraphDraft>()
                .eq(PaperGraphDraft::getTaskId, task.getId())
                .eq(PaperGraphDraft::getDeleted, 0L)
                .orderByDesc(PaperGraphDraft::getId)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        Map<String, Object> output = parseJsonObject(task.getOutputData());
        Long outputDraftId = output == null ? null : toLong(output.get("draftId"));
        if (outputDraftId != null) {
            PaperGraphDraft draft = draftMapper.selectById(outputDraftId);
            if (draft != null && (draft.getDeleted() == null || draft.getDeleted() == 0L)) {
                return draft;
            }
        }
        PaperGraphDraft draft = new PaperGraphDraft();
        draft.setProjectId(projectId);
        draft.setPaperId(paperId);
        draft.setTaskId(task.getId());
        draft.setStatus(DRAFT_GENERATING);
        draft.setModelName(model.modelName());
        draft.setModelProfileId(model.profileId());
        draft.setCreatedBy(userId);
        draft.setUpdatedBy(userId);
        draftMapper.insert(draft);
        taskService.saveOutputData(task.getId(), JsonUtils.toJson(Map.of("draftId", draft.getId())));
        return draft;
    }

    private Map<String, Object> readWork(PaperGraphDraft draft) {
        Map<String, Object> work = parseJsonObject(draft.getWorkJson());
        return work == null ? new LinkedHashMap<>() : work;
    }

    private void saveStage(TaskRecord task, PaperGraphDraft draft, Map<String, Object> work,
                           String stage, int progress, Long userId) {
        PaperGraphDraft patch = new PaperGraphDraft();
        patch.setId(draft.getId());
        patch.setCurrentStage(stage);
        patch.setStatus(STAGE_COMPLETED.equals(stage) ? DRAFT_READY : DRAFT_GENERATING);
        patch.setWorkJson(JsonUtils.toJson(work));
        if (work.containsKey("understanding")) {
            patch.setUnderstandingJson(JsonUtils.toJson(work.get("understanding")));
        }
        patch.setUpdatedBy(userId);
        draftMapper.updateById(patch);
        draft.setCurrentStage(stage);
        draft.setStatus(patch.getStatus());
        taskService.updateStage(task.getId(), stage, progress);
    }

    private void markDraftFailed(PaperGraphDraft draft, String message, Long userId) {
        if (draft == null || draft.getId() == null) {
            return;
        }
        try {
            PaperGraphDraft patch = new PaperGraphDraft();
            patch.setId(draft.getId());
            patch.setStatus(DRAFT_FAILED);
            patch.setErrorMessage(truncate(message, 480));
            patch.setUpdatedBy(userId);
            draftMapper.updateById(patch);
        } catch (RuntimeException ex) {
            log.warn("更新草稿失败状态异常 draftId={} cause={}", draft.getId(), ex.getMessage());
        }
    }

    private int stageRank(String stage) {
        if (stage == null) {
            return 0;
        }
        return switch (stage) {
            case STAGE_UNDERSTAND -> 1;
            case STAGE_EXTRACT -> 2;
            case STAGE_ASSEMBLE -> 3;
            case STAGE_RELATE -> 4;
            case STAGE_VALIDATE -> 5;
            case STAGE_COMPLETED -> 6;
            default -> 0;
        };
    }

    // ------------------------------------------------------------------ 模型调用与 JSON

    private Map<String, Object> callJson(EffectiveModelResolver.ResolvedModel model, String systemPrompt,
                                         String userPrompt, String stageName, int maxAttempts,
                                         Predicate<Map<String, Object>> validator, boolean required) {
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String raw = model.client().complete(systemPrompt, userPrompt);
                Map<String, Object> parsed = parseJsonObject(raw);
                if (parsed != null && validator.test(parsed)) {
                    return parsed;
                }
                // 模型输出达到长度上限时 JSON 会被截断：保留 nodes 数组中已完整的节点，避免整张图谱失败
                if (parsed == null) {
                    Map<String, Object> salvaged = salvageNodesObject(raw);
                    if (salvaged != null && validator.test(salvaged)) {
                        log.warn("{}第 {}/{} 次输出被截断，已保留完整节点 {} 个",
                                stageName, attempt, maxAttempts, ((List<?>) salvaged.get("nodes")).size());
                        return salvaged;
                    }
                }
                String rawInfo = raw == null ? "null"
                        : "len=" + raw.length()
                        + " head=" + truncate(raw, 240)
                        + " tail=" + (raw.length() > 240 ? raw.substring(raw.length() - 160) : "");
                log.warn("{}第 {}/{} 次输出无法解析或缺少必要字段 parsed={} {}",
                        stageName, attempt, maxAttempts, parsed != null, rawInfo);
            } catch (RuntimeException ex) {
                lastError = ex;
                log.warn("{}第 {}/{} 次模型调用失败：{}", stageName, attempt, maxAttempts, ex.getMessage());
            }
        }
        if (required) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                    stageName + "失败，请稍后重试" + (lastError == null ? "" : "：" + lastError.getMessage()));
        }
        return null;
    }

    private Map<String, Object> parseJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        Map<?, ?> parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        return asMap(parsed);
    }

    /**
     * 截断 JSON 兜底：从 "nodes" 数组中逐个提取完整的节点对象，丢弃末尾不完整对象。
     * 仅用于节点提取阶段，避免一次输出超长导致整张图谱草稿失败。
     */
    private Map<String, Object> salvageNodesObject(String raw) {
        if (raw == null) {
            return null;
        }
        int nodesKey = raw.indexOf("\"nodes\"");
        if (nodesKey < 0) {
            return null;
        }
        int arrayStart = raw.indexOf('[', nodesKey);
        if (arrayStart < 0) {
            return null;
        }
        List<Object> nodes = new ArrayList<>();
        int cursor = arrayStart + 1;
        int length = raw.length();
        while (cursor < length) {
            char current = raw.charAt(cursor);
            if (current == ' ' || current == '\n' || current == '\r' || current == '\t' || current == ',') {
                cursor++;
                continue;
            }
            if (current != '{') {
                break;
            }
            int end = findObjectEnd(raw, cursor);
            if (end < 0) {
                break;
            }
            Map<?, ?> parsed = JsonUtils.fromJson(raw.substring(cursor, end + 1), Map.class);
            if (parsed != null) {
                nodes.add(parsed);
            }
            cursor = end + 1;
        }
        if (nodes.isEmpty()) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nodes", nodes);
        result.put("_salvaged", true);
        return result;
    }

    /** 返回与起始花括号配对的结束位置；未闭合返回 -1 */
    private int findObjectEnd(String raw, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escape = false;
        for (int i = start; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (inString) {
                if (escape) {
                    escape = false;
                } else if (ch == '\\') {
                    escape = true;
                } else if (ch == '"') {
                    inString = false;
                }
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private String baseMeta(Paper paper) {
        return "论文ID：" + paper.getId() + "\n"
                + "标题：" + safe(paper.getTitle()) + "\n"
                + "摘要：" + safe(paper.getAbstractText()) + "\n"
                + "关键词：" + safe(paper.getKeywords()) + "\n";
    }

    private String anchorBlock(List<SourceAnchor> anchors) {
        if (anchors == null || anchors.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder("自动识别的图表/公式位置线索（仅辅助定位，不得编造原文）：\n");
        int limit = Math.min(anchors.size(), 40);
        for (int i = 0; i < limit; i++) {
            SourceAnchor anchor = anchors.get(i);
            builder.append("- [").append(anchor.kind()).append("] 第").append(anchor.pageNumber())
                    .append("页");
            if (anchor.section() != null && !anchor.section().isBlank()) {
                builder.append(" | 章节=").append(anchor.section().trim());
            }
            builder.append(" | ").append(truncate(anchor.label(), 120)).append('\n');
        }
        return builder.toString();
    }

    private String safeSegmentText(List<Segment> segments) {
        if (segments == null || segments.isEmpty()) {
            return "";
        }
        return segments.get(0).text();
    }

    // ---- 证据/节点/关系解析 ----

    private List<EvidenceDraft> parseEvidenceList(Object raw) {
        List<EvidenceDraft> result = new ArrayList<>();
        if (!(raw instanceof List<?> list)) {
            return result;
        }
        for (Object element : list) {
            Map<String, Object> map = asMap(element);
            if (map == null) {
                continue;
            }
            EvidenceDraft evidence = new EvidenceDraft();
            String rawNature = trimToNull(map.get("evidenceNature"));
            evidence.evidenceNature = PaperGraphSchema.normalizeEvidenceNature(rawNature);
            if (evidence.evidenceNature == null) {
                evidence.evidenceNature = PaperGraphSchema.EVIDENCE_DIRECT;
                evidence.needsConfirmation = true;
            }
            evidence.sourceKind = PaperGraphSchema.normalizeSourceKind(trimToNull(map.get("sourceKind")));
            evidence.pageNumber = toInteger(map.get("pageNumber"));
            evidence.section = truncate(trimToNull(map.get("section")), 255);
            evidence.evidenceText = truncate(trimToNull(map.get("evidenceText")), 2000);
            evidence.reasoning = truncate(trimToNull(map.get("reasoning")), 2000);
            evidence.evidenceLevel = PaperGraphSchema.normalizeEvidenceLevel(
                    trimToNull(map.get("evidenceLevel")));
            evidence.needsConfirmation = toBoolean(map.get("needsConfirmation"));
            if (evidence.evidenceText == null) {
                continue;
            }
            result.add(evidence);
        }
        return result;
    }

    private Map<String, Object> issue(String targetType, String targetKey, String issueType,
                                      String message, String suggestion) {
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("targetType", targetType);
        issue.put("targetKey", targetKey);
        issue.put("issueType", issueType);
        issue.put("message", message);
        issue.put("suggestion", suggestion);
        return issue;
    }

    // ---- work JSON 序列化/反序列化 ----

    private Map<String, Object> serializeExtractions(Map<String, List<NodeDraft>> extractions) {
        Map<String, Object> result = new LinkedHashMap<>();
        extractions.forEach((board, list) -> result.put(board, serializeNodes(list)));
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, List<NodeDraft>> deserializeExtractions(Object raw) {
        Map<String, List<NodeDraft>> result = new LinkedHashMap<>();
        Map<String, Object> map = asMap(raw);
        if (map == null) {
            return result;
        }
        map.forEach((board, value) -> result.put(board, deserializeNodes(value)));
        return result;
    }

    private List<Map<String, Object>> serializeNodes(List<NodeDraft> nodes) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (NodeDraft node : nodes) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("key", node.key);
            map.put("board", node.board);
            map.put("knowledgeType", node.knowledgeType);
            map.put("title", node.title);
            map.put("summary", node.summary);
            map.put("content", node.content);
            map.put("claimNature", node.claimNature);
            map.put("methodNature", node.methodNature);
            map.put("parentKey", node.parentKey);
            map.put("attributes", node.attributes);
            map.put("confidence", node.confidence);
            map.put("needsConfirmation", node.needsConfirmation);
            map.put("sortOrder", node.sortOrder);
            map.put("evidence", serializeEvidence(node.evidence));
            result.add(map);
        }
        return result;
    }

    private List<NodeDraft> deserializeNodes(Object raw) {
        List<NodeDraft> result = new ArrayList<>();
        for (Map<String, Object> map : asMapList(raw)) {
            NodeDraft node = new NodeDraft();
            node.key = trimToNull(map.get("key"));
            node.board = PaperGraphSchema.normalizeBoard(trimToNull(map.get("board")));
            node.knowledgeType = trimToNull(map.get("knowledgeType"));
            node.title = trimToNull(map.get("title"));
            node.summary = trimToNull(map.get("summary"));
            node.content = trimToNull(map.get("content"));
            node.claimNature = PaperGraphSchema.normalizeClaimNature(trimToNull(map.get("claimNature")),
                    PaperGraphSchema.CLAIM_AUTHOR);
            node.methodNature = PaperGraphSchema.normalizeMethodNature(trimToNull(map.get("methodNature")));
            node.parentKey = trimToNull(map.get("parentKey"));
            Map<String, Object> attributes = asMap(map.get("attributes"));
            node.attributes = attributes == null ? new LinkedHashMap<>() : attributes;
            node.confidence = toConfidence(map.get("confidence"));
            node.needsConfirmation = toBoolean(map.get("needsConfirmation"));
            node.sortOrder = toInteger(map.get("sortOrder")) == null ? 0 : toInteger(map.get("sortOrder"));
            node.evidence = deserializeEvidence(map.get("evidence"));
            if (node.key != null) {
                result.add(node);
            }
        }
        return result;
    }

    private List<Map<String, Object>> serializeEvidence(List<EvidenceDraft> evidence) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (EvidenceDraft item : evidence) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("evidenceNature", item.evidenceNature);
            map.put("sourceKind", item.sourceKind);
            map.put("pageNumber", item.pageNumber);
            map.put("section", item.section);
            map.put("evidenceText", item.evidenceText);
            map.put("reasoning", item.reasoning);
            map.put("evidenceLevel", item.evidenceLevel);
            map.put("chunkId", item.chunkId);
            map.put("needsConfirmation", item.needsConfirmation);
            result.add(map);
        }
        return result;
    }

    private List<EvidenceDraft> deserializeEvidence(Object raw) {
        List<EvidenceDraft> result = new ArrayList<>();
        for (Map<String, Object> map : asMapList(raw)) {
            EvidenceDraft evidence = new EvidenceDraft();
            evidence.evidenceNature = PaperGraphSchema.normalizeEvidenceNature(
                    trimToNull(map.get("evidenceNature")));
            evidence.sourceKind = PaperGraphSchema.normalizeSourceKind(trimToNull(map.get("sourceKind")));
            evidence.pageNumber = toInteger(map.get("pageNumber"));
            evidence.section = trimToNull(map.get("section"));
            evidence.evidenceText = trimToNull(map.get("evidenceText"));
            evidence.reasoning = trimToNull(map.get("reasoning"));
            evidence.evidenceLevel = PaperGraphSchema.normalizeEvidenceLevel(
                    trimToNull(map.get("evidenceLevel")));
            evidence.chunkId = toLong(map.get("chunkId"));
            evidence.needsConfirmation = toBoolean(map.get("needsConfirmation"));
            result.add(evidence);
        }
        return result;
    }

    private List<Map<String, Object>> serializeRelations(List<RelationDraft> relations) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (RelationDraft relation : relations) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("key", relation.key);
            map.put("sourceKey", relation.sourceKey);
            map.put("targetKey", relation.targetKey);
            map.put("relationType", relation.relationType);
            map.put("description", relation.description);
            map.put("evidenceNature", relation.evidenceNature);
            map.put("confidence", relation.confidence);
            map.put("needsConfirmation", relation.needsConfirmation);
            map.put("evidence", serializeEvidence(relation.evidence));
            result.add(map);
        }
        return result;
    }

    private List<RelationDraft> deserializeRelations(Object raw) {
        List<RelationDraft> result = new ArrayList<>();
        for (Map<String, Object> map : asMapList(raw)) {
            RelationDraft relation = new RelationDraft();
            relation.key = trimToNull(map.get("key"));
            relation.sourceKey = trimToNull(map.get("sourceKey"));
            relation.targetKey = trimToNull(map.get("targetKey"));
            relation.relationType = KnowledgeRelationTypes.normalizeSemantic(
                    trimToNull(map.get("relationType")));
            relation.description = trimToNull(map.get("description"));
            relation.evidenceNature = PaperGraphSchema.normalizeEvidenceNature(
                    trimToNull(map.get("evidenceNature")));
            relation.confidence = toConfidence(map.get("confidence"));
            relation.needsConfirmation = toBoolean(map.get("needsConfirmation"));
            relation.evidence = deserializeEvidence(map.get("evidence"));
            result.add(relation);
        }
        return result;
    }

    // ---- 通用类型转换 ----

    private Map<String, Object> asMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private List<Map<String, Object>> asMapList(Object value) {
        if (!(value instanceof List<?> list)) {
            return new ArrayList<>();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object element : list) {
            Map<String, Object> map = asMap(element);
            if (map != null) {
                result.add(map);
            }
        }
        return result;
    }

    private List<?> asList(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private String makeUniqueKey(String key, Set<String> usedKeys) {
        String candidate = key;
        int suffix = 2;
        while (!usedKeys.add(candidate)) {
            candidate = key + "_" + suffix++;
        }
        return candidate;
    }

    private String trimToNull(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private Integer toInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean toBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        if (value instanceof String text) {
            return "true".equalsIgnoreCase(text.trim()) || "1".equals(text.trim());
        }
        return false;
    }

    private BigDecimal toConfidence(Object value) {
        BigDecimal raw = null;
        if (value instanceof Number number) {
            raw = BigDecimal.valueOf(number.doubleValue());
        } else if (value instanceof String text && !text.isBlank()) {
            try {
                raw = new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        if (raw == null) {
            return null;
        }
        double clamped = Math.max(0d, Math.min(1d, raw.doubleValue()));
        return BigDecimal.valueOf(clamped).setScale(3, RoundingMode.HALF_UP);
    }

    private double confidenceValue(BigDecimal value) {
        return value == null ? 0d : value.doubleValue();
    }

    /**
     * 模型调用上下文 ThreadLocal 封装，避免业务代码直接依赖观测包细节。
     */
    private static final class ModelCallContextHolder {
        private ModelCallContextHolder() {
        }

        static void open(Long userId, Long taskId) {
            com.researchos.observability.ModelCallContext.open(userId, null, taskId, "PAPER_GRAPH");
        }

        static void clear() {
            com.researchos.observability.ModelCallContext.clear();
        }
    }
}
