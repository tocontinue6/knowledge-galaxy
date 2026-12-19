package com.researchos.feedback;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.conversation.Conversation;
import com.researchos.conversation.Message;
import com.researchos.conversation.mapper.ConversationMapper;
import com.researchos.conversation.mapper.MessageMapper;
import com.researchos.feedback.dto.AnswerFeedbackRequest;
import com.researchos.feedback.dto.AnswerFeedbackResponse;
import com.researchos.feedback.dto.FeedbackSummary;
import com.researchos.feedback.mapper.AnswerFeedbackMapper;
import com.researchos.memory.service.MemoryExtractionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 回答质量反馈：只允许会话所有者评价助手回答，重复提交按更新处理，取消采用软删除。
 */
@Service
public class AnswerFeedbackService {

    private static final int MAX_EXPORT_ROWS = 5000;
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AnswerFeedbackMapper feedbackMapper;
    private final MessageMapper messageMapper;
    private final ConversationMapper conversationMapper;
    private final MemoryExtractionService memoryExtractionService;

    public AnswerFeedbackService(AnswerFeedbackMapper feedbackMapper, MessageMapper messageMapper,
                                 ConversationMapper conversationMapper,
                                 MemoryExtractionService memoryExtractionService) {
        this.feedbackMapper = feedbackMapper;
        this.messageMapper = messageMapper;
        this.conversationMapper = conversationMapper;
        this.memoryExtractionService = memoryExtractionService;
    }

    @Transactional(rollbackFor = Exception.class)
    public AnswerFeedbackResponse submit(Long userId, Long messageId, AnswerFeedbackRequest request) {
        Message message = requireOwnedAssistantMessage(userId, messageId);
        String comment = trimToNull(request.comment());
        List<AnswerFeedback> existing = feedbackMapper.selectList(new LambdaQueryWrapper<AnswerFeedback>()
                .eq(AnswerFeedback::getUserId, userId)
                .eq(AnswerFeedback::getMessageId, messageId)
                .eq(AnswerFeedback::getDeleted, 0L)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            AnswerFeedback patch = new AnswerFeedback();
            patch.setId(existing.get(0).getId());
            patch.setRating(request.rating());
            patch.setComment(comment);
            feedbackMapper.updateById(patch);
            // 评论含长期偏好信号时提炼候选记忆（规则提炼，只写候选表）
            memoryExtractionService.extractFromFeedback(userId, existing.get(0).getId(), comment);
            return toResponse(feedbackMapper.selectById(existing.get(0).getId()));
        }
        AnswerFeedback row = new AnswerFeedback();
        row.setMessageId(messageId);
        row.setRunId(message.getAgentRunId());
        row.setUserId(userId);
        row.setModelName(message.getModelName());
        row.setRating(request.rating());
        row.setComment(comment);
        row.setDeleted(0L);
        feedbackMapper.insert(row);
        memoryExtractionService.extractFromFeedback(userId, row.getId(), comment);
        return toResponse(row);
    }

    /** 取消评价：不存在时视为已取消，保持幂等 */
    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long userId, Long messageId) {
        requireOwnedAssistantMessage(userId, messageId);
        List<AnswerFeedback> existing = feedbackMapper.selectList(new LambdaQueryWrapper<AnswerFeedback>()
                .eq(AnswerFeedback::getUserId, userId)
                .eq(AnswerFeedback::getMessageId, messageId)
                .eq(AnswerFeedback::getDeleted, 0L));
        for (AnswerFeedback row : existing) {
            AnswerFeedback patch = new AnswerFeedback();
            patch.setId(row.getId());
            patch.setDeleted(row.getId());
            feedbackMapper.updateById(patch);
        }
    }

    public List<FeedbackSummary> listByConversation(Long userId, Long conversationId) {
        requireOwnedConversation(userId, conversationId);
        List<Long> messageIds = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                        .eq(Message::getConversationId, conversationId)
                        .eq(Message::getDeleted, 0L)
                        .eq(Message::getRole, "ASSISTANT"))
                .stream().map(Message::getId).toList();
        if (messageIds.isEmpty()) {
            return List.of();
        }
        return feedbackMapper.selectList(new LambdaQueryWrapper<AnswerFeedback>()
                        .eq(AnswerFeedback::getUserId, userId)
                        .eq(AnswerFeedback::getDeleted, 0L)
                        .in(AnswerFeedback::getMessageId, messageIds))
                .stream()
                .map(row -> new FeedbackSummary(row.getMessageId(), row.getRating()))
                .toList();
    }

    /** 管理端导出：只含评价与关联标识，不含用户输入内容 */
    public byte[] exportCsv(LocalDate from, LocalDate to) {
        List<AnswerFeedback> rows = feedbackMapper.selectList(new LambdaQueryWrapper<AnswerFeedback>()
                .eq(AnswerFeedback::getDeleted, 0L)
                .ge(AnswerFeedback::getCreatedAt, from.atStartOfDay())
                .lt(AnswerFeedback::getCreatedAt, to.plusDays(1).atStartOfDay())
                .orderByDesc(AnswerFeedback::getId)
                .last("LIMIT " + MAX_EXPORT_ROWS));
        StringBuilder builder = new StringBuilder("\uFEFF");
        builder.append("时间,用户编号,消息编号,运行编号,模型,评价,备注\n");
        for (AnswerFeedback row : rows) {
            builder.append(csv(row.getCreatedAt() == null ? "" : row.getCreatedAt().format(TIME_FORMAT)))
                    .append(',').append(row.getUserId())
                    .append(',').append(row.getMessageId())
                    .append(',').append(row.getRunId() == null ? "" : String.valueOf(row.getRunId()))
                    .append(',').append(csv(row.getModelName()))
                    .append(',').append(csv(row.getRating()))
                    .append(',').append(csv(row.getComment()))
                    .append('\n');
        }
        return builder.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private Message requireOwnedAssistantMessage(Long userId, Long messageId) {
        Message message = messageMapper.selectById(messageId);
        if (message == null || (message.getDeleted() != null && message.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "消息不存在或已删除");
        }
        if (!"ASSISTANT".equals(message.getRole())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "仅助手回答可评价");
        }
        Conversation conversation = conversationMapper.selectById(message.getConversationId());
        if (conversation == null || (conversation.getDeleted() != null && conversation.getDeleted() != 0L)
                || !userId.equals(conversation.getUserId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权评价该回答");
        }
        return message;
    }

    private void requireOwnedConversation(Long userId, Long conversationId) {
        Conversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || (conversation.getDeleted() != null && conversation.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "会话不存在或已删除");
        }
        if (!userId.equals(conversation.getUserId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权查看该会话反馈");
        }
    }

    private AnswerFeedbackResponse toResponse(AnswerFeedback row) {
        return new AnswerFeedbackResponse(row.getId(), row.getMessageId(), row.getRunId(),
                row.getModelName(), row.getRating(), row.getComment(), row.getCreatedAt());
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String csv(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replace("\"", "\"\"");
        return text.contains(",") || text.contains("\"") || text.contains("\n")
                ? "\"" + text + "\"" : text;
    }
}
