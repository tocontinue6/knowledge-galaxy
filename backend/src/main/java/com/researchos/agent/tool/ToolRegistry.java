package com.researchos.agent.tool;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeMatcher;
import com.researchos.knowledge.KnowledgeTypes;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperService;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import com.researchos.retrieval.RetrievalService;
import com.researchos.retrieval.dto.RetrievalItem;
import com.researchos.retrieval.dto.RetrievalPreviewResponse;
import com.researchos.task.TaskRecord;
import com.researchos.task.mapper.TaskMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 工具注册表（PRD 8.4 的 10 个 MVP 工具）。
 * 所有工具只能访问当前项目的数据；写工具必须由用户确认后才落库。
 * 不在此处做跨项目查询，项目隔离依赖各查询自带的 project_id 过滤。
 */
@Component
public class ToolRegistry {

    private final ProjectMapper projectMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final KnowledgeMatcher knowledgeMatcher;
    private final GraphToolset graphToolset;
    private final TaskMapper taskMapper;
    private final RetrievalService retrievalService;
    private final PaperService paperService;
    private final Map<String, AgentTool> tools;

    public ToolRegistry(ProjectMapper projectMapper, ProjectPaperMapper projectPaperMapper,
                        PaperMapper paperMapper, PaperChunkMapper paperChunkMapper,
                        KnowledgeItemMapper knowledgeItemMapper, KnowledgeMatcher knowledgeMatcher,
                        GraphToolset graphToolset, TaskMapper taskMapper,
                        RetrievalService retrievalService, PaperService paperService) {
        this.projectMapper = projectMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.knowledgeMatcher = knowledgeMatcher;
        this.graphToolset = graphToolset;
        this.taskMapper = taskMapper;
        this.retrievalService = retrievalService;
        this.paperService = paperService;

        Map<String, AgentTool> registry = new LinkedHashMap<>();
        registry.put("get_project_context", new AgentTool("get_project_context", "项目背景",
                "读取项目名称、研究方向与资料规模", false, false, this::getProjectContext));
        registry.put("list_project_papers", new AgentTool("list_project_papers", "项目文献",
                "列出项目内文献及解析状态", false, false, this::listProjectPapers));
        registry.put("get_paper_detail", new AgentTool("get_paper_detail", "文献详情",
                "读取单篇文献元数据与摘要", false, false,
                List.of(ToolParam.number("paperId", true, 1, Integer.MAX_VALUE, "文献编号")), 3,
                this::getPaperDetail));
        registry.put("get_paper_chunks", new AgentTool("get_paper_chunks", "文献片段",
                "读取单篇文献的前若干分块", false, false,
                List.of(ToolParam.number("paperId", true, 1, Integer.MAX_VALUE, "文献编号")), 2,
                this::getPaperChunks));
        registry.put("search_knowledge", new AgentTool("search_knowledge", "知识检索",
                "按关键词检索项目内已审核知识，可按类型收窄", false, false,
                List.of(ToolParam.text("query", true, 200, "检索词或问句"),
                        ToolParam.text("knowledgeType", false, 32, "知识类型，未登记时忽略"),
                        ToolParam.number("limit", false, 1, 10, "返回条数，默认 5")), 2,
                this::searchKnowledge));
        registry.put("search_papers", new AgentTool("search_papers", "证据检索",
                "双路召回项目文献分块与已审核知识，可按 query 与 paperId 收窄", false, false,
                List.of(ToolParam.text("query", true, 500, "检索词或问句"),
                        ToolParam.number("paperId", false, 1, Integer.MAX_VALUE, "限定文献编号")), 2,
                this::searchPapers));
        registry.put("get_citation_evidence", new AgentTool("get_citation_evidence", "引用证据",
                "按分块编号读取可引用的原文证据", false, false,
                List.of(ToolParam.number("chunkId", true, 1, Integer.MAX_VALUE, "分块编号")), 3,
                this::getCitationEvidence));
        registry.put("get_task_status", new AgentTool("get_task_status", "任务状态",
                "查询当前用户最近任务的处理状态", false, false, this::getTaskStatus));
        registry.put("create_knowledge_draft", new AgentTool("create_knowledge_draft", "创建知识草稿",
                "把回答保存为待审核知识（需用户确认）", true, true,
                List.of(ToolParam.text("reason", false, 200, "保存原因")), 1,
                this::pendingConfirmation));
        registry.put("save_research_note", new AgentTool("save_research_note", "保存研究笔记",
                "保存研究笔记（需用户确认）", true, true,
                List.of(ToolParam.text("title", false, 120, "笔记标题")), 1,
                this::pendingConfirmation));
        graphToolset.tools().forEach(tool -> registry.put(tool.name(), tool));
        this.tools = Collections.unmodifiableMap(registry);
    }

    public ToolResult invoke(String name, ToolContext context, Map<String, Object> args) {
        AgentTool tool = tools.get(name);
        if (tool == null) {
            return ToolResult.fail("未知工具：" + name);
        }
        return tool.executor().apply(context, args == null ? Map.of() : args);
    }

    public boolean isWriteTool(String name) {
        AgentTool tool = tools.get(name);
        return tool != null && tool.write();
    }

    public boolean requiresConfirmation(String name) {
        AgentTool tool = tools.get(name);
        return tool != null && tool.requiresConfirmation();
    }

    public List<String> names() {
        return List.copyOf(tools.keySet());
    }

    public AgentTool tool(String name) {
        return tools.get(name);
    }

    public List<AgentTool> tools() {
        return List.copyOf(tools.values());
    }

    private ToolResult getProjectContext(ToolContext context, Map<String, Object> args) {
        if (context.getProjectId() == null && context.getPaperId() == null) {
            return getUserContext(context);
        }
        if (context.getProjectId() == null) {
            Paper paper = paperMapper.selectById(context.getPaperId());
            if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
                return ToolResult.fail("文献不存在或已删除");
            }
            context.setUserOverview("当前论文概览：标题「" + safe(paper.getTitle()) + "」；摘要："
                    + truncate(safe(paper.getAbstractText()), 400));
            Map<String, Object> summary = map(
                    "name", safe(paper.getTitle()),
                    "researchField", "",
                    "description", truncate(paper.getAbstractText(), 120),
                    "paperCount", 1,
                    "approvedKnowledgeCount", 0);
            return ToolResult.ok(summary);
        }
        Project project = projectMapper.selectById(context.getProjectId());
        if (project == null || (project.getDeleted() != null && project.getDeleted() != 0L)) {
            return ToolResult.fail("项目不存在或已删除");
        }
        List<Long> projectPaperIds = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                        .eq(ProjectPaper::getProjectId, context.getProjectId())
                        .eq(ProjectPaper::getDeleted, 0L))
                .stream().map(ProjectPaper::getPaperId).distinct().toList();
        List<Paper> projectPapers = projectPaperIds.isEmpty() ? List.of()
                : paperMapper.selectBatchIds(projectPaperIds).stream()
                        .filter(paper -> paper.getDeleted() == null || paper.getDeleted() == 0L)
                        .toList();
        long paperCount = projectPapers.size();
        long knowledgeCount = knowledgeItemMapper.selectCount(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, context.getProjectId())
                .eq(KnowledgeItem::getReviewStatus, "APPROVED")
                .eq(KnowledgeItem::getDeleted, 0L));
        context.setUserOverview(buildProjectOverview(project, projectPapers, knowledgeCount));
        Map<String, Object> summary = map(
                "name", safe(project.getName()),
                "researchField", safe(project.getResearchField()),
                "description", truncate(project.getDescription(), 120),
                "paperCount", paperCount,
                "approvedKnowledgeCount", knowledgeCount);
        return ToolResult.ok(summary);
    }

    private String buildProjectOverview(Project project, List<Paper> papers, long knowledgeCount) {
        StringBuilder builder = new StringBuilder();
        builder.append("项目数据概览（当前项目，可用于回答数量、清单与范围类问题）：")
                .append("项目「").append(truncate(safe(project.getName()), 60)).append("」");
        if (project.getResearchField() != null && !project.getResearchField().isBlank()) {
            builder.append("，研究方向：").append(truncate(project.getResearchField(), 40));
        }
        builder.append("；文献 ").append(papers.size()).append(" 篇");
        if (!papers.isEmpty()) {
            List<Paper> preview = papers.size() > 20 ? papers.subList(0, 20) : papers;
            builder.append("，包括：").append(String.join("；", preview.stream()
                    .map(paper -> truncate(safe(paper.getTitle()), 60)).toList()));
            if (papers.size() > preview.size()) {
                builder.append(" 等");
            }
        }
        builder.append("；已审核知识 ").append(knowledgeCount).append(" 条。");
        return builder.toString();
    }

    /** 全局对话背景：汇总当前用户可访问的全部项目、文献与已审核知识 */
    private ToolResult getUserContext(ToolContext context) {
        Long scopeUserId = "ADMIN".equals(context.getRoleCode()) ? null : context.getUserId();
        LambdaQueryWrapper<Project> projectWrapper = new LambdaQueryWrapper<Project>()
                .eq(Project::getDeleted, 0L)
                .eq(scopeUserId != null, Project::getUserId, scopeUserId)
                .orderByDesc(Project::getId);
        long projectCount = projectMapper.selectCount(new LambdaQueryWrapper<Project>()
                .eq(Project::getDeleted, 0L)
                .eq(scopeUserId != null, Project::getUserId, scopeUserId));
        List<Project> projects = projectMapper.selectList(projectWrapper.last("LIMIT 12"));
        long paperCount = paperService.countAccessible(context.getUserId(), context.getRoleCode());
        List<Paper> papers = paperService.listAccessible(context.getUserId(), context.getRoleCode(), 20);
        List<Long> projectIds = accessibleProjectIds(scopeUserId);
        long knowledgeCount;
        if (scopeUserId == null) {
            knowledgeCount = knowledgeItemMapper.selectCount(new LambdaQueryWrapper<KnowledgeItem>()
                    .eq(KnowledgeItem::getReviewStatus, "APPROVED")
                    .eq(KnowledgeItem::getDeleted, 0L));
        } else if (projectIds.isEmpty()) {
            knowledgeCount = 0;
        } else {
            knowledgeCount = knowledgeItemMapper.selectCount(new LambdaQueryWrapper<KnowledgeItem>()
                    .in(KnowledgeItem::getProjectId, projectIds)
                    .eq(KnowledgeItem::getReviewStatus, "APPROVED")
                    .eq(KnowledgeItem::getDeleted, 0L));
        }
        context.setUserOverview(buildUserOverview(projectCount, projects, paperCount, papers,
                knowledgeCount));
        return ToolResult.ok(map(
                "name", "全部数据",
                "projectCount", projectCount,
                "paperCount", paperCount,
                "approvedKnowledgeCount", knowledgeCount));
    }

    private String buildUserOverview(long projectCount, List<Project> projects, long paperCount,
                                     List<Paper> papers, long knowledgeCount) {
        StringBuilder builder = new StringBuilder();
        builder.append("用户数据概览（当前账号可访问的全部数据，可用于回答数量、清单与范围类问题）：")
                .append("项目 ").append(projectCount).append(" 个");
        if (!projects.isEmpty()) {
            builder.append("（")
                    .append(String.join("、", projects.stream()
                            .map(project -> truncate(safe(project.getName()), 40)).toList()))
                    .append("）");
        }
        builder.append("；文献 ").append(paperCount).append(" 篇");
        if (!papers.isEmpty()) {
            builder.append("，包括：")
                    .append(String.join("；", papers.stream()
                            .map(paper -> truncate(safe(paper.getTitle()), 60)).toList()));
            if (paperCount > papers.size()) {
                builder.append(" 等");
            }
        }
        builder.append("；已审核知识 ").append(knowledgeCount).append(" 条。");
        return builder.toString();
    }

    private List<Long> accessibleProjectIds(Long scopeUserId) {
        if (scopeUserId == null) {
            return projectMapper.selectList(new LambdaQueryWrapper<Project>()
                            .select(Project::getId)
                            .eq(Project::getDeleted, 0L))
                    .stream().map(Project::getId).toList();
        }
        return projectMapper.selectList(new LambdaQueryWrapper<Project>()
                        .select(Project::getId)
                        .eq(Project::getUserId, scopeUserId)
                        .eq(Project::getDeleted, 0L))
                .stream().map(Project::getId).toList();
    }

    private ToolResult listProjectPapers(ToolContext context, Map<String, Object> args) {
        if (context.getProjectId() == null && context.getPaperId() == null) {
            if (!context.hasUserOverview()) {
                getUserContext(context);
            }
            List<Paper> all = paperService.listAccessible(context.getUserId(), context.getRoleCode(), 100);
            context.setPapers(all);
            List<Map<String, Object>> summaries = new ArrayList<>();
            for (Paper paper : all) {
                summaries.add(map("paperId", paper.getId(), "title", safe(paper.getTitle()),
                        "parseStatus", safe(paper.getParseStatus()), "pageCount", paper.getPageCount()));
            }
            return ToolResult.ok(map("count", all.size(), "papers", summaries),
                    map("papers", all));
        }
        List<Long> paperIds = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                        .eq(ProjectPaper::getProjectId, context.getProjectId())
                        .eq(ProjectPaper::getDeleted, 0L))
                .stream().map(ProjectPaper::getPaperId).distinct().toList();
        if (paperIds.isEmpty()) {
            context.setPapers(List.of());
            return ToolResult.ok(map("count", 0), map("papers", List.of()));
        }
        List<Paper> papers = paperMapper.selectBatchIds(paperIds).stream()
                .filter(paper -> paper.getDeleted() == null || paper.getDeleted() == 0L)
                .toList();
        context.setPapers(papers);
        List<Map<String, Object>> summaries = new ArrayList<>();
        for (Paper paper : papers) {
            summaries.add(map("paperId", paper.getId(), "title", safe(paper.getTitle()),
                    "parseStatus", safe(paper.getParseStatus()), "pageCount", paper.getPageCount()));
        }
        return ToolResult.ok(map("count", papers.size(), "papers", summaries),
                map("papers", papers));
    }

    private ToolResult getPaperDetail(ToolContext context, Map<String, Object> args) {
        Long paperId = ToolArgs.longValue(args, "paperId");
        if (paperId == null) {
            return ToolResult.fail("缺少文献编号");
        }
        if (!canAccessPaper(context, paperId)) {
            return ToolResult.fail("文献不属于当前项目");
        }
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return ToolResult.fail("文献不存在或已删除");
        }
        return ToolResult.ok(map(
                "paperId", paper.getId(),
                "title", safe(paper.getTitle()),
                "publicationYear", paper.getPublicationYear(),
                "journal", safe(paper.getJournal()),
                "pageCount", paper.getPageCount(),
                "parseStatus", safe(paper.getParseStatus()),
                "abstract", truncate(paper.getAbstractText(), 200)));
    }

    private ToolResult getPaperChunks(ToolContext context, Map<String, Object> args) {
        Long paperId = ToolArgs.longValue(args, "paperId");
        if (paperId == null) {
            return ToolResult.fail("缺少文献编号");
        }
        if (!canAccessPaper(context, paperId)) {
            return ToolResult.fail("文献不属于当前项目");
        }
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paperId)
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex)
                .last("LIMIT 3"));
        List<Map<String, Object>> summaries = new ArrayList<>();
        for (PaperChunk chunk : chunks) {
            summaries.add(map("chunkId", chunk.getId(), "pageNumber", chunk.getPageNumber(),
                    "sectionTitle", safe(chunk.getSectionTitle()),
                    "text", truncate(chunk.getChunkText(), 120)));
        }
        return ToolResult.ok(map("count", chunks.size(), "chunks", summaries));
    }

    /**
     * 知识检索：按问句词元相关度召回，不再返回与问题无关的"最新 N 条"。
     * 类型过滤只在类型已登记时生效，未登记类型忽略过滤，避免被注册表校验拦截。
     */
    private ToolResult searchKnowledge(ToolContext context, Map<String, Object> args) {
        String query = ToolArgs.text(args, "query");
        if (query == null) {
            query = context.getQuery();
        }
        if (query == null || query.isBlank()) {
            return ToolResult.ok(map("hitCount", 0, "query", ""), map("items", List.of()));
        }
        int limit = ToolArgs.intValue(args, "limit", 5, 1, 10);
        String type = ToolArgs.text(args, "knowledgeType");
        boolean typeFilter = type != null && KnowledgeTypes.isValid(type.toUpperCase());
        List<KnowledgeMatcher.Match> matches;
        if (context.getProjectId() != null) {
            matches = knowledgeMatcher.match(context.getProjectId(), query, 30);
        } else if (context.getPaperId() != null) {
            return ToolResult.fail("当前会话仅绑定单篇论文，无法检索项目知识");
        } else {
            Long scopeUserId = "ADMIN".equals(context.getRoleCode()) ? null : context.getUserId();
            matches = knowledgeMatcher.matchByProjects(accessibleProjectIds(scopeUserId), query, 30);
        }
        List<Map<String, Object>> summaries = new ArrayList<>();
        List<KnowledgeItem> matched = new ArrayList<>();
        for (KnowledgeMatcher.Match match : matches) {
            KnowledgeItem item = match.item();
            if (typeFilter && !type.equalsIgnoreCase(item.getKnowledgeType())) {
                continue;
            }
            matched.add(item);
            summaries.add(map("knowledgeId", item.getId(), "title", safe(item.getTitle()),
                    "knowledgeType", safe(item.getKnowledgeType()),
                    "confidence", item.getConfidence(),
                    "score", round(match.score()),
                    "content", truncate(item.getContent(), 160)));
            if (summaries.size() >= limit) {
                break;
            }
        }
        // 命中的知识同时回填给编排器，参与证据融合（工具输出本身不进入回答上下文）
        context.addKnowledgeItems(matched);
        return ToolResult.ok(map("hitCount", summaries.size(), "query", query),
                map("items", summaries));
    }

    private ToolResult searchPapers(ToolContext context, Map<String, Object> args) {
        String query = ToolArgs.text(args, "query");
        Long paperId = ToolArgs.longValue(args, "paperId");
        String effectiveQuery = query == null ? context.getQuery() : query;
        RetrievalPreviewResponse preview;
        if (context.getProjectId() == null) {
            Long boundPaperId = context.getPaperId();
            if (boundPaperId != null) {
                if (paperId != null && !paperId.equals(boundPaperId)) {
                    return ToolResult.fail("当前会话仅允许检索绑定的文献");
                }
                preview = retrievalService.previewForPaper(boundPaperId, context.getUserId(),
                        context.getRoleCode(), effectiveQuery, 6);
            } else {
                // 全局对话：检索当前用户可访问的全部文献与已审核知识
                preview = retrievalService.previewForUser(context.getUserId(), context.getRoleCode(),
                        effectiveQuery, 6);
            }
        } else {
            List<Long> focusIds = resolveFocusPaperIds(context, paperId);
            if (focusIds.isEmpty()) {
                preview = retrievalService.preview(context.getProjectId(), context.getUserId(),
                        context.getRoleCode(), effectiveQuery, 6, null);
            } else if (focusIds.size() == 1) {
                preview = previewFocusedPaper(context, focusIds.get(0), effectiveQuery);
                if (preview == null) {
                    preview = retrievalService.preview(context.getProjectId(), context.getUserId(),
                            context.getRoleCode(), effectiveQuery, 6, null);
                }
            } else {
                List<RetrievalItem> mergedItems = new ArrayList<>();
                StringBuilder mergedContext = new StringBuilder();
                String mode = "KEYWORD_ONLY";
                boolean degraded = true;
                boolean vectorReady = false;
                for (Long focusId : focusIds) {
                    RetrievalPreviewResponse one = previewFocusedPaper(context, focusId, effectiveQuery);
                    if (one == null) {
                        continue;
                    }
                    mergedItems.addAll(one.items());
                    if (!one.context().isBlank()) {
                        mergedContext.append(one.context()).append("\n\n");
                    }
                    mode = one.mode();
                    degraded = one.degraded();
                    vectorReady = vectorReady || one.vectorReady();
                }
                if (mergedItems.isEmpty()) {
                    preview = retrievalService.preview(context.getProjectId(), context.getUserId(),
                            context.getRoleCode(), effectiveQuery, 6, null);
                } else {
                    List<RetrievalItem> top = mergedItems.stream()
                            .distinct()
                            .sorted(Comparator.comparingDouble(RetrievalItem::score).reversed())
                            .limit(6)
                            .toList();
                    preview = new RetrievalPreviewResponse(effectiveQuery, mode, degraded, vectorReady, 6,
                            0L, top, mergedContext.toString().trim());
                }
            }
        }
        context.setRetrievalItems(preview.items());
        context.setRetrievalContext(preview.context());
        List<Map<String, Object>> summaries = new ArrayList<>();
        for (RetrievalItem item : preview.items()) {
            summaries.add(map("type", item.type(), "paperId", item.paperId(), "chunkId", item.chunkId(),
                    "pageNumber", item.pageNumber(), "score", item.score()));
        }
        return ToolResult.ok(map("hitCount", preview.items().size(), "mode", preview.mode()),
                map("items", preview.items()));
    }

    /** 工具显式 paperId 优先，其次本轮附加/会话聚焦论文；去重并限制数量 */
    private List<Long> resolveFocusPaperIds(ToolContext context, Long paperId) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        if (paperId != null) {
            ids.add(paperId);
        } else if (context.getContextPaperIds() != null) {
            context.getContextPaperIds().stream()
                    .filter(java.util.Objects::nonNull)
                    .filter(id -> id > 0)
                    .forEach(ids::add);
        }
        return new ArrayList<>(ids);
    }

    /** 聚焦论文检索：项目内文献按项目权限与论文过滤；其他可访问文献按单篇权限检索 */
    private RetrievalPreviewResponse previewFocusedPaper(ToolContext context, Long paperId, String query) {
        if (paperInProject(paperId, context.getProjectId())) {
            return retrievalService.preview(context.getProjectId(), context.getUserId(),
                    context.getRoleCode(), query, 6, paperId);
        }
        if (paperService.canAccess(paperId, context.getUserId(), context.getRoleCode())) {
            return retrievalService.previewForPaper(paperId, context.getUserId(),
                    context.getRoleCode(), query, 6);
        }
        return null;
    }

    private ToolResult getCitationEvidence(ToolContext context, Map<String, Object> args) {
        Long chunkId = ToolArgs.longValue(args, "chunkId");
        if (chunkId == null) {
            return ToolResult.fail("缺少分块编号");
        }
        PaperChunk chunk = paperChunkMapper.selectById(chunkId);
        if (chunk == null || (chunk.getDeleted() != null && chunk.getDeleted() != 0L)) {
            return ToolResult.fail("引用证据不存在");
        }
        if (chunk.getPaperId() == null || !canAccessPaper(context, chunk.getPaperId())) {
            return ToolResult.fail("引用证据不属于当前项目");
        }
        Paper paper = paperMapper.selectById(chunk.getPaperId());
        return ToolResult.ok(map(
                "chunkId", chunk.getId(),
                "paperId", chunk.getPaperId(),
                "paperTitle", paper == null ? "" : safe(paper.getTitle()),
                "pageNumber", chunk.getPageNumber(),
                "sectionTitle", safe(chunk.getSectionTitle()),
                "text", truncate(chunk.getChunkText(), 200)));
    }

    private ToolResult getTaskStatus(ToolContext context, Map<String, Object> args) {
        List<TaskRecord> tasks = taskMapper.selectList(new LambdaQueryWrapper<TaskRecord>()
                .eq(TaskRecord::getUserId, context.getUserId())
                .eq(TaskRecord::getDeleted, 0L)
                .orderByDesc(TaskRecord::getId)
                .last("LIMIT 5"));
        List<Map<String, Object>> summaries = new ArrayList<>();
        for (TaskRecord task : tasks) {
            summaries.add(map("taskId", task.getId(), "taskType", safe(task.getTaskType()),
                    "status", safe(task.getStatus()), "progress", task.getProgress()));
        }
        return ToolResult.ok(map("count", tasks.size(), "tasks", summaries));
    }

    private ToolResult pendingConfirmation(ToolContext context, Map<String, Object> args) {
        return ToolResult.ok(map("status", "WAITING_CONFIRMATION",
                "message", "写操作需用户确认后才会执行"));
    }

    /** 项目会话按项目归属校验；独立论文会话限绑定文献；全局对话按用户可访问文献校验 */
    private boolean canAccessPaper(ToolContext context, Long paperId) {
        if (context.getProjectId() != null) {
            return paperInProject(paperId, context.getProjectId());
        }
        if (context.getPaperId() != null) {
            return context.getPaperId().equals(paperId);
        }
        return paperService.canAccess(paperId, context.getUserId(), context.getRoleCode());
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

    private double round(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            result.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return result;
    }
}
