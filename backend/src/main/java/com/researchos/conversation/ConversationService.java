package com.researchos.conversation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.citation.CitationService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.conversation.dto.ConversationResponse;
import com.researchos.conversation.dto.CreateConversationRequest;
import com.researchos.conversation.dto.ImportReaderHistoryRequest;
import com.researchos.conversation.dto.ImportReaderHistoryResponse;
import com.researchos.conversation.dto.MessageResponse;
import com.researchos.conversation.dto.RecentConversationResponse;
import com.researchos.conversation.dto.SelectionContext;
import com.researchos.conversation.dto.UpdateConversationRequest;
import com.researchos.conversation.mapper.ConversationMapper;
import com.researchos.conversation.mapper.MessageMapper;
import com.researchos.literature.PaperService;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.ModelProfileService;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 会话与消息的读取用例。权限规则：
 * 会话只对创建者本人可见；绑定项目的会话额外校验项目归属，绑定论文的会话额外校验论文可访问。
 */
@Service
public class ConversationService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_CATEGORY_SIZE = 50;
    private static final int RECENT_SCAN_LIMIT = 20;
    private static final int MAX_SELECTION_CHARS = 4000;
    private static final int TITLE_MAX_CHARS = 30;

    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final CitationService citationService;
    private final ProjectAccessGuard accessGuard;
    private final AuditService auditService;
    private final EffectiveModelResolver modelResolver;
    private final ModelProfileService modelProfileService;
    private final PaperService paperService;

    public ConversationService(ConversationMapper conversationMapper, MessageMapper messageMapper,
                               CitationService citationService, ProjectAccessGuard accessGuard,
                               AuditService auditService, EffectiveModelResolver modelResolver,
                               ModelProfileService modelProfileService, PaperService paperService) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.citationService = citationService;
        this.accessGuard = accessGuard;
        this.auditService = auditService;
        this.modelResolver = modelResolver;
        this.modelProfileService = modelProfileService;
        this.paperService = paperService;
    }

    /**
     * 列表排序固定为：置顶优先 → 最近消息时间 → 编号倒序。
     * projectId / paperId 精确过滤；scope=GENERAL 仅通用对话，scope=UNASSIGNED_PAPER 仅未归属项目论文。
     */
    public PageResult<ConversationResponse> list(Long userId, String roleCode, Long projectId, Long paperId,
                                                 String scope, String keyword, Boolean favoriteOnly,
                                                 Boolean archived, String category, int pageNum, int pageSize) {
        if (projectId != null) {
            accessGuard.require(projectId, userId, roleCode);
        }
        if (paperId != null) {
            paperService.requireAccessible(paperId, userId, roleCode);
        }
        String safeScope = normalizeScope(scope);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String safeKeyword = trimToNull(keyword);
        String safeCategory = trimToNull(category);
        boolean onlyFavorite = Boolean.TRUE.equals(favoriteOnly);
        boolean onlyArchived = Boolean.TRUE.equals(archived);
        LambdaQueryWrapper<Conversation> wrapper = new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getUserId, userId)
                .eq(Conversation::getDeleted, 0L)
                .eq(Conversation::getArchived, onlyArchived ? 1 : 0)
                .eq(projectId != null, Conversation::getProjectId, projectId)
                .eq(paperId != null, Conversation::getPaperId, paperId)
                .like(safeKeyword != null, Conversation::getTitle, safeKeyword)
                .eq(onlyFavorite, Conversation::getIsFavorite, 1)
                .eq(safeCategory != null, Conversation::getCategory, safeCategory)
                .orderByDesc(Conversation::getIsPinned)
                .orderByDesc(Conversation::getLastMessageAt)
                .orderByDesc(Conversation::getId);
        if ("GENERAL".equals(safeScope)) {
            wrapper.isNull(Conversation::getProjectId).isNull(Conversation::getPaperId);
        } else if ("UNASSIGNED_PAPER".equals(safeScope)) {
            wrapper.isNull(Conversation::getProjectId).isNotNull(Conversation::getPaperId);
        } else if ("NO_PROJECT".equals(safeScope)) {
            wrapper.isNull(Conversation::getProjectId);
        }
        Page<Conversation> page = conversationMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<ConversationResponse> records = page.getRecords().stream()
                .map(conversation -> toResponse(conversation, userId)).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    /**
     * 当前用户使用过的非空分类，去重后按字典序返回，最多 50 个。
     */
    public List<String> categories(Long userId) {
        return conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                        .select(Conversation::getCategory)
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getDeleted, 0L)
                        .eq(Conversation::getArchived, 0)
                        .isNotNull(Conversation::getCategory)
                        .ne(Conversation::getCategory, "")
                        .groupBy(Conversation::getCategory)
                        .orderByAsc(Conversation::getCategory)
                        .last("LIMIT " + MAX_CATEGORY_SIZE))
                .stream()
                .map(Conversation::getCategory)
                .filter(Objects::nonNull)
                .toList();
    }

    public ConversationResponse create(Long userId, String roleCode, CreateConversationRequest request) {
        validateBinding(request.projectId(), request.paperId(), userId, roleCode);
        Conversation conversation = new Conversation();
        conversation.setUserId(userId);
        conversation.setProjectId(request.projectId());
        conversation.setPaperId(request.paperId());
        conversation.setTitle(request.title() == null || request.title().isBlank() ? "新会话" : request.title().trim());
        conversation.setCategory(trimToNull(request.category()));
        conversation.setMessageCount(0);
        conversation.setCreatedBy(userId);
        conversation.setUpdatedBy(userId);
        conversationMapper.insert(conversation);
        Map<String, Object> detail = new HashMap<>();
        detail.put("projectId", request.projectId());
        detail.put("paperId", request.paperId());
        detail.put("category", conversation.getCategory());
        auditService.record(userId, "CONVERSATION_CREATE", "CONVERSATION", conversation.getId(), detail);
        return toResponse(conversationMapper.selectById(conversation.getId()), userId);
    }

    public ConversationResponse get(Long conversationId, Long userId, String roleCode) {
        return toResponse(requireOwned(conversationId, userId, roleCode), userId);
    }

    /**
     * 最近活跃会话：优先带论文的会话（按最近消息时间倒序），没有时回落最近通用会话。
     */
    public RecentConversationResponse recent(Long userId, String roleCode) {
        List<Conversation> paperConversations = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getDeleted, 0L)
                        .eq(Conversation::getArchived, 0)
                        .isNotNull(Conversation::getPaperId)
                        .orderByDesc(Conversation::getLastMessageAt)
                        .orderByDesc(Conversation::getCreatedAt)
                        .orderByDesc(Conversation::getId)
                        .last("LIMIT " + RECENT_SCAN_LIMIT));
        for (Conversation conversation : paperConversations) {
            if (canAccess(conversation, userId, roleCode)) {
                return toRecentResponse(conversation);
            }
        }
        List<Conversation> generalConversations = conversationMapper.selectList(
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getDeleted, 0L)
                        .eq(Conversation::getArchived, 0)
                        .isNull(Conversation::getProjectId)
                        .isNull(Conversation::getPaperId)
                        .orderByDesc(Conversation::getLastMessageAt)
                        .orderByDesc(Conversation::getCreatedAt)
                        .orderByDesc(Conversation::getId)
                        .last("LIMIT " + RECENT_SCAN_LIMIT));
        for (Conversation conversation : generalConversations) {
            if (canAccess(conversation, userId, roleCode)) {
                return toRecentResponse(conversation);
            }
        }
        return null;
    }

    /**
     * 阅读器本地历史迁移：按 user_id + sourceKey 幂等，不重新调用模型、不产生用量。
     */
    @Transactional(rollbackFor = Exception.class)
    public ImportReaderHistoryResponse importReaderHistory(Long userId, String roleCode,
                                                           ImportReaderHistoryRequest request) {
        if (request.paperId() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少论文编号");
        }
        validateBinding(request.projectId(), request.paperId(), userId, roleCode);
        String sourceKey = request.sourceKey().trim();
        Conversation existing = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getUserId, userId)
                .eq(Conversation::getSourceKey, sourceKey)
                .eq(Conversation::getDeleted, 0L)
                .last("LIMIT 1"));
        if (existing != null) {
            return new ImportReaderHistoryResponse(existing.getId(), 0, true);
        }
        List<ImportReaderHistoryRequest.ImportMessage> messages = request.messages();
        LocalDateTime now = LocalDateTime.now();
        Conversation conversation = new Conversation();
        conversation.setUserId(userId);
        conversation.setProjectId(request.projectId());
        conversation.setPaperId(request.paperId());
        conversation.setSourceKey(sourceKey);
        conversation.setTitle(resolveImportTitle(request, messages));
        conversation.setMessageCount(messages.size());
        conversation.setLastMessageAt(now);
        conversation.setCreatedBy(userId);
        conversation.setUpdatedBy(userId);
        conversationMapper.insert(conversation);

        int imported = 0;
        for (ImportReaderHistoryRequest.ImportMessage item : messages) {
            String role = item.role() == null ? "" : item.role().trim().toUpperCase();
            if (!"USER".equals(role) && !"ASSISTANT".equals(role)) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "历史消息角色仅支持 USER / ASSISTANT");
            }
            String content = item.content() == null ? "" : item.content().trim();
            if (content.isEmpty()) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "历史消息内容不能为空");
            }
            SelectionContext context = "USER".equals(role) ? normalizeSelection(item.context()) : null;
            Message message = new Message();
            message.setConversationId(conversation.getId());
            message.setRole(role);
            message.setContent(content);
            message.setStatus("COMPLETED");
            message.setContextJson(context == null ? null : JsonUtils.toJson(context));
            messageMapper.insert(message);
            imported++;
        }
        auditService.record(userId, "CONVERSATION_IMPORT_READER", "CONVERSATION", conversation.getId(),
                Map.of("paperId", request.paperId(), "imported", imported));
        return new ImportReaderHistoryResponse(conversation.getId(), imported, false);
    }

    /**
     * 更新会话设置：标题、置顶、收藏、分类任选其一，未提供的字段保持不变。
     */
    public ConversationResponse updateSettings(Long conversationId, Long userId, String roleCode,
                                               UpdateConversationRequest request) {
        requireOwned(conversationId, userId, roleCode);
        boolean hasTitle = request.title() != null;
        String title = hasTitle ? request.title().trim() : null;
        if (hasTitle && title.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "标题不能为空");
        }
        if (!hasTitle && request.pinned() == null && request.favorite() == null
                && request.archived() == null && request.category() == null) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "请至少提供一项要修改的内容");
        }

        LambdaUpdateWrapper<Conversation> update = new LambdaUpdateWrapper<Conversation>()
                .eq(Conversation::getId, conversationId)
                .eq(Conversation::getDeleted, 0L)
                .set(Conversation::getUpdatedBy, userId);
        if (hasTitle) {
            update.set(Conversation::getTitle, title);
        }
        if (request.pinned() != null) {
            update.set(Conversation::getIsPinned, request.pinned() ? 1 : 0);
        }
        if (request.favorite() != null) {
            update.set(Conversation::getIsFavorite, request.favorite() ? 1 : 0);
        }
        if (request.archived() != null) {
            update.set(Conversation::getArchived, request.archived() ? 1 : 0);
        }
        if (request.category() != null) {
            update.set(Conversation::getCategory, trimToNull(request.category()));
        }
        conversationMapper.update(null, update);

        Map<String, Object> detail = new HashMap<>();
        detail.put("title", title);
        detail.put("pinned", request.pinned());
        detail.put("favorite", request.favorite());
        detail.put("archived", request.archived());
        detail.put("category", request.category());
        auditService.record(userId, "CONVERSATION_UPDATE", "CONVERSATION", conversationId, detail);
        return toResponse(conversationMapper.selectById(conversationId), userId);
    }

    /**
     * 迁移会话归属：只修改 project_id，保留全部历史消息、引用与知识来源。
     * projectId 为空表示移出项目；目标项目必须属于当前用户且可访问。
     */
    public ConversationResponse moveProject(Long conversationId, Long userId, String roleCode,
                                            Long projectId) {
        Conversation conversation = requireOwned(conversationId, userId, roleCode);
        if (projectId != null) {
            accessGuard.require(projectId, userId, roleCode);
        }
        Long oldProjectId = conversation.getProjectId();
        conversationMapper.update(null, new LambdaUpdateWrapper<Conversation>()
                .eq(Conversation::getId, conversationId)
                .eq(Conversation::getDeleted, 0L)
                .set(Conversation::getProjectId, projectId)
                .set(Conversation::getUpdatedBy, userId));
        Map<String, Object> detail = new HashMap<>();
        detail.put("fromProjectId", oldProjectId);
        detail.put("toProjectId", projectId);
        auditService.record(userId, "CONVERSATION_MOVE_PROJECT", "CONVERSATION", conversationId, detail);
        return toResponse(conversationMapper.selectById(conversationId), userId);
    }

    /**
     * 锁定/解除会话模型：锁定后统一解析器优先使用该档案，输入区切换会同步更新锁定。
     *
     * @param modelProfileId 为空表示解除锁定
     */
    public ConversationResponse lockModel(Long conversationId, Long userId, String roleCode,
                                          Long modelProfileId) {
        requireOwned(conversationId, userId, roleCode);
        if (modelProfileId != null) {
            modelProfileService.requireUsable(userId, modelProfileId);
        }
        conversationMapper.update(null, new LambdaUpdateWrapper<Conversation>()
                .eq(Conversation::getId, conversationId)
                .eq(Conversation::getDeleted, 0L)
                .set(Conversation::getModelProfileId, modelProfileId)
                .set(Conversation::getUpdatedBy, userId));
        if (modelProfileId == null) {
            auditService.record(userId, "CONVERSATION_UNLOCK_MODEL", "CONVERSATION", conversationId,
                    Map.of("locked", false));
        } else {
            auditService.record(userId, "CONVERSATION_LOCK_MODEL", "CONVERSATION", conversationId,
                    Map.of("modelProfileId", modelProfileId));
        }
        return toResponse(conversationMapper.selectById(conversationId), userId);
    }

    public void delete(Long conversationId, Long userId, String roleCode) {
        requireOwned(conversationId, userId, roleCode);
        conversationMapper.update(null, new LambdaUpdateWrapper<Conversation>()
                .eq(Conversation::getId, conversationId)
                .eq(Conversation::getDeleted, 0L)
                .set(Conversation::getDeleted, conversationId)
                .set(Conversation::getUpdatedBy, userId));
        messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getConversationId, conversationId)
                .eq(Message::getDeleted, 0L)
                .set(Message::getDeleted, conversationId));
        auditService.record(userId, "CONVERSATION_DELETE", "CONVERSATION", conversationId, null);
    }

    /**
     * 消息按时间正序返回；ASSISTANT 消息附带通过校验的引用，USER 消息附带选区上下文。
     */
    public PageResult<MessageResponse> messages(Long conversationId, Long userId, String roleCode,
                                                int pageNum, int pageSize) {
        requireOwned(conversationId, userId, roleCode);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<Message> page = messageMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<Message>()
                        .eq(Message::getConversationId, conversationId)
                        .eq(Message::getDeleted, 0L)
                        .orderByAsc(Message::getId));
        List<MessageResponse> records = page.getRecords().stream().map(this::toMessageResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public Conversation requireOwned(Long conversationId, Long userId, String roleCode) {
        Conversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || (conversation.getDeleted() != null && conversation.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "会话不存在或已删除");
        }
        if (!conversation.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该会话");
        }
        if (conversation.getProjectId() != null) {
            accessGuard.require(conversation.getProjectId(), userId, roleCode);
        }
        if (conversation.getPaperId() != null) {
            paperService.requireAccessible(conversation.getPaperId(), userId, roleCode);
        }
        return conversation;
    }

    public MessageResponse toMessageResponse(Message message) {
        SelectionContext context = JsonUtils.fromJson(message.getContextJson(), SelectionContext.class);
        return new MessageResponse(message.getId(), message.getConversationId(), message.getAgentRunId(),
                message.getParentMessageId(), message.getRole(), message.getContent(), message.getStatus(),
                message.getModelName(), message.getCreatedAt(),
                "ASSISTANT".equals(message.getRole())
                        ? citationService.listByMessage(message.getId()) : List.of(),
                context);
    }

    private void validateBinding(Long projectId, Long paperId, Long userId, String roleCode) {
        if (paperId != null) {
            if (projectId != null) {
                paperService.requireAccessibleInProject(projectId, paperId, userId, roleCode);
            } else {
                paperService.requireAccessible(paperId, userId, roleCode);
            }
        } else if (projectId != null) {
            accessGuard.require(projectId, userId, roleCode);
        }
    }

    private boolean canAccess(Conversation conversation, Long userId, String roleCode) {
        try {
            requireOwned(conversation.getId(), userId, roleCode);
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }

    private RecentConversationResponse toRecentResponse(Conversation conversation) {
        return new RecentConversationResponse(conversation.getId(), conversation.getProjectId(),
                conversation.getPaperId(), paperService.titleOf(conversation.getPaperId()));
    }

    private SelectionContext normalizeSelection(SelectionContext context) {
        if (context == null) {
            return null;
        }
        String text = context.text() == null ? "" : context.text().trim();
        if (text.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "选区文本不能为空");
        }
        if (text.length() > MAX_SELECTION_CHARS) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "选区文本不能超过 4000 个字符");
        }
        Integer pageFrom = context.pageFrom() == null || context.pageFrom() < 1 ? null : context.pageFrom();
        Integer pageTo = context.pageTo() == null ? pageFrom : context.pageTo();
        if (pageTo != null && pageFrom != null && pageTo < pageFrom) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "选区结束页不能小于起始页");
        }
        return new SelectionContext(text, pageFrom, pageTo);
    }

    private String resolveImportTitle(ImportReaderHistoryRequest request,
                                      List<ImportReaderHistoryRequest.ImportMessage> messages) {
        if (request.title() != null && !request.title().isBlank()) {
            return truncate(request.title().trim());
        }
        for (ImportReaderHistoryRequest.ImportMessage item : messages) {
            if ("USER".equalsIgnoreCase(item.role()) && item.content() != null && !item.content().isBlank()) {
                return truncate(item.content().trim());
            }
        }
        return "论文阅读对话";
    }

    private String truncate(String text) {
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() > TITLE_MAX_CHARS ? flat.substring(0, TITLE_MAX_CHARS) : flat;
    }

    private ConversationResponse toResponse(Conversation conversation, Long userId) {
        Long effective = modelResolver.resolveEffectiveProfileId(userId,
                conversation.getModelProfileId(), conversation.getProjectId());
        return new ConversationResponse(conversation.getId(), conversation.getProjectId(),
                conversation.getPaperId(), paperService.titleOf(conversation.getPaperId()),
                conversation.getModelProfileId(), effective, conversation.getTitle(),
                conversation.getMessageCount(), conversation.getLastMessageAt(),
                conversation.getCreatedAt(), conversation.getIsPinned(),
                conversation.getIsFavorite(),
                conversation.getArchived() == null ? 0 : conversation.getArchived(),
                conversation.getCategory());
    }

    private String normalizeScope(String scope) {
        String value = trimToNull(scope);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase();
        if (!"GENERAL".equals(upper) && !"UNASSIGNED_PAPER".equals(upper)
                && !"NO_PROJECT".equals(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "scope 仅支持 GENERAL / UNASSIGNED_PAPER / NO_PROJECT");
        }
        return upper;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
