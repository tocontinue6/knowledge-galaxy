package com.researchos.agent.tool;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeMatcher;
import com.researchos.knowledge.KnowledgeTypes;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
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
import java.util.LinkedHashMap;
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
    private final Map<String, AgentTool> tools;

    public ToolRegistry(ProjectMapper projectMapper, ProjectPaperMapper projectPaperMapper,
                        PaperMapper paperMapper, PaperChunkMapper paperChunkMapper,
                        KnowledgeItemMapper knowledgeItemMapper, KnowledgeMatcher knowledgeMatcher,
                        GraphToolset graphToolset, TaskMapper taskMapper,
                        RetrievalService retrievalService) {
        this.projectMapper = projectMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.knowledgeMatcher = knowledgeMatcher;
        this.graphToolset = graphToolset;
        this.taskMapper = taskMapper;
        this.retrievalService = retrievalService;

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
        Project project = projectMapper.selectById(context.getProjectId());
        if (project == null || (project.getDeleted() != null && project.getDeleted() != 0L)) {
            return ToolResult.fail("项目不存在或已删除");
        }
        long paperCount = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, context.getProjectId())
                .eq(ProjectPaper::getDeleted, 0L));
        long knowledgeCount = knowledgeItemMapper.selectCount(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, context.getProjectId())
                .eq(KnowledgeItem::getReviewStatus, "APPROVED")
                .eq(KnowledgeItem::getDeleted, 0L));
        Map<String, Object> summary = map(
                "name", safe(project.getName()),
                "researchField", safe(project.getResearchField()),
                "description", truncate(project.getDescription(), 120),
                "paperCount", paperCount,
                "approvedKnowledgeCount", knowledgeCount);
        return ToolResult.ok(summary);
    }

    private ToolResult listProjectPapers(ToolContext context, Map<String, Object> args) {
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
        if (context.getProjectId() == null) {
            return ToolResult.fail("当前会话未绑定项目，无法检索项目知识");
        }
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
        List<KnowledgeMatcher.Match> matches = knowledgeMatcher.match(context.getProjectId(), query, 30);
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
        RetrievalPreviewResponse preview;
        if (context.getProjectId() == null) {
            Long boundPaperId = context.getPaperId();
            if (boundPaperId == null) {
                return ToolResult.fail("当前会话未绑定项目或论文，无法检索资料");
            }
            if (paperId != null && !paperId.equals(boundPaperId)) {
                return ToolResult.fail("当前会话仅允许检索绑定的文献");
            }
            preview = retrievalService.previewForPaper(boundPaperId, context.getUserId(),
                    context.getRoleCode(), query == null ? context.getQuery() : query, 6);
        } else {
            preview = retrievalService.preview(context.getProjectId(),
                    context.getUserId(), context.getRoleCode(),
                    query == null ? context.getQuery() : query, 6, paperId);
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

    /** 项目会话按项目归属校验；独立论文会话只允许访问当前绑定的文献 */
    private boolean canAccessPaper(ToolContext context, Long paperId) {
        if (context.getProjectId() != null) {
            return paperInProject(paperId, context.getProjectId());
        }
        return context.getPaperId() != null && context.getPaperId().equals(paperId);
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
