package com.researchos.conversation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.citation.CitationService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.conversation.dto.ConversationResponse;
import com.researchos.conversation.dto.CreateConversationRequest;
import com.researchos.conversation.dto.MessageResponse;
import com.researchos.conversation.dto.UpdateConversationRequest;
import com.researchos.conversation.mapper.ConversationMapper;
import com.researchos.conversation.mapper.MessageMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.ModelProfileService;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 会话与消息的读取用例。权限规则：
 * 会话只对创建者本人可见；绑定项目的会话额外校验项目归属，防止项目权限被移除后仍可读旧内容。
 */
@Service
public class ConversationService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_CATEGORY_SIZE = 50;

    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final CitationService citationService;
    private final ProjectAccessGuard accessGuard;
    private final AuditService auditService;
    private final EffectiveModelResolver modelResolver;
    private final ModelProfileService modelProfileService;

    public ConversationService(ConversationMapper conversationMapper, MessageMapper messageMapper,
                               CitationService citationService, ProjectAccessGuard accessGuard,
                               AuditService auditService, EffectiveModelResolver modelResolver,
                               ModelProfileService modelProfileService) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.citationService = citationService;
        this.accessGuard = accessGuard;
        this.auditService = auditService;
        this.modelResolver = modelResolver;
        this.modelProfileService = modelProfileService;
    }

    /**
     * 列表排序固定为：置顶优先 → 最近消息时间 → 编号倒序。
     * keyword 只匹配标题，favoriteOnly 仅返回收藏，category 精确匹配。
     */
    public PageResult<ConversationResponse> list(Long userId, String roleCode, Long projectId,
                                                 String keyword, Boolean favoriteOnly, String category,
                                                 int pageNum, int pageSize) {
        if (projectId != null) {
            accessGuard.require(projectId, userId, roleCode);
        }
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String safeKeyword = trimToNull(keyword);
        String safeCategory = trimToNull(category);
        boolean onlyFavorite = Boolean.TRUE.equals(favoriteOnly);
        Page<Conversation> page = conversationMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, userId)
                        .eq(Conversation::getDeleted, 0L)
                        .eq(projectId != null, Conversation::getProjectId, projectId)
                        .like(safeKeyword != null, Conversation::getTitle, safeKeyword)
                        .eq(onlyFavorite, Conversation::getIsFavorite, 1)
                        .eq(safeCategory != null, Conversation::getCategory, safeCategory)
                        .orderByDesc(Conversation::getIsPinned)
                        .orderByDesc(Conversation::getLastMessageAt)
                        .orderByDesc(Conversation::getId));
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
        if (request.projectId() != null) {
            accessGuard.require(request.projectId(), userId, roleCode);
        }
        Conversation conversation = new Conversation();
        conversation.setUserId(userId);
        conversation.setProjectId(request.projectId());
        conversation.setTitle(request.title() == null || request.title().isBlank() ? "新会话" : request.title().trim());
        conversation.setCategory(trimToNull(request.category()));
        conversation.setMessageCount(0);
        conversation.setCreatedBy(userId);
        conversation.setUpdatedBy(userId);
        conversationMapper.insert(conversation);
        Map<String, Object> detail = new HashMap<>();
        detail.put("projectId", request.projectId());
        detail.put("category", conversation.getCategory());
        auditService.record(userId, "CONVERSATION_CREATE", "CONVERSATION", conversation.getId(), detail);
        return toResponse(conversationMapper.selectById(conversation.getId()), userId);
    }

    public ConversationResponse get(Long conversationId, Long userId, String roleCode) {
        return toResponse(requireOwned(conversationId, userId, roleCode), userId);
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
                && request.category() == null) {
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
        if (request.category() != null) {
            update.set(Conversation::getCategory, trimToNull(request.category()));
        }
        conversationMapper.update(null, update);

        Map<String, Object> detail = new HashMap<>();
        detail.put("title", title);
        detail.put("pinned", request.pinned());
        detail.put("favorite", request.favorite());
        detail.put("category", request.category());
        auditService.record(userId, "CONVERSATION_UPDATE", "CONVERSATION", conversationId, detail);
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
     * 消息按时间正序返回；ASSISTANT 消息附带通过校验的引用。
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
        return conversation;
    }

    public MessageResponse toMessageResponse(Message message) {
        return new MessageResponse(message.getId(), message.getConversationId(), message.getAgentRunId(),
                message.getParentMessageId(), message.getRole(), message.getContent(), message.getStatus(),
                message.getModelName(), message.getCreatedAt(),
                "ASSISTANT".equals(message.getRole())
                        ? citationService.listByMessage(message.getId()) : List.of());
    }

    private ConversationResponse toResponse(Conversation conversation, Long userId) {
        Long effective = modelResolver.resolveEffectiveProfileId(userId,
                conversation.getModelProfileId(), conversation.getProjectId());
        return new ConversationResponse(conversation.getId(), conversation.getProjectId(),
                conversation.getModelProfileId(), effective, conversation.getTitle(),
                conversation.getMessageCount(), conversation.getLastMessageAt(),
                conversation.getCreatedAt(), conversation.getIsPinned(),
                conversation.getIsFavorite(), conversation.getCategory());
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
