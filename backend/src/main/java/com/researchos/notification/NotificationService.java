package com.researchos.notification;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.notification.dto.NotificationResponse;
import com.researchos.notification.mapper.NotificationMapper;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 站内通知用例：写入（由小组等业务触发）与用户侧读取/已读/删除。
 * 通知是业务写入的附带动作，写入失败不阻断业务主流程。
 */
@Service
public class NotificationService {

    /** 通知类型：与前端展示文案一一对应 */
    public static final String TYPE_GROUP_APPLICATION = "GROUP_APPLICATION";
    public static final String TYPE_GROUP_APPROVED = "GROUP_APPROVED";
    public static final String TYPE_GROUP_REJECTED = "GROUP_REJECTED";
    public static final String TYPE_GROUP_DISCUSSION = "GROUP_DISCUSSION";
    public static final String TYPE_GROUP_ANNOUNCEMENT = "GROUP_ANNOUNCEMENT";
    public static final String TYPE_GROUP_EXIT = "GROUP_EXIT";
    public static final String TYPE_RESOURCE_SHARED = "RESOURCE_SHARED";
    public static final String TYPE_PAPER_GRAPH = "PAPER_GRAPH";
    public static final String TYPE_PAPER_MAINLINE = "PAPER_MAINLINE";
    public static final String TYPE_SYSTEM = "SYSTEM";

    /** 业务对象类型：小组与申请 */
    public static final String BUSINESS_GROUP = "GROUP";
    public static final String BUSINESS_APPLICATION = "GROUP_APPLICATION";
    public static final String BUSINESS_SHARE = "SHARE";
    public static final String BUSINESS_FILE = "FILE";
    public static final String BUSINESS_PAPER_GRAPH = "PAPER_GRAPH";
    public static final String BUSINESS_PAPER_MAINLINE = "PAPER_MAINLINE";

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_TITLE_LENGTH = 255;

    private final NotificationMapper notificationMapper;
    private final AuditService auditService;

    public NotificationService(NotificationMapper notificationMapper, AuditService auditService) {
        this.notificationMapper = notificationMapper;
        this.auditService = auditService;
    }

    public void notify(Long userId, String notifyType, String title, String content,
                       String businessType, Long businessId) {
        if (userId == null) {
            return;
        }
        Notification row = new Notification();
        row.setUserId(userId);
        row.setNotifyType(notifyType == null ? TYPE_SYSTEM : notifyType);
        row.setTitle(clip(title));
        row.setContent(content);
        row.setBusinessType(businessType);
        row.setBusinessId(businessId);
        row.setReadFlag(0);
        notificationMapper.insert(row);
    }

    public void notifyAll(Collection<Long> userIds, String notifyType, String title, String content,
                          String businessType, Long businessId) {
        if (userIds == null) {
            return;
        }
        userIds.stream().distinct().forEach(userId ->
                notify(userId, notifyType, title, content, businessType, businessId));
    }

    public PageResult<NotificationResponse> list(Long userId, boolean unreadOnly, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getDeleted, 0L)
                .eq(unreadOnly, Notification::getReadFlag, 0)
                .orderByDesc(Notification::getId);
        Page<Notification> page = notificationMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<NotificationResponse> records = page.getRecords().stream().map(this::toResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public long unreadCount(Long userId) {
        Long count = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getReadFlag, 0)
                .eq(Notification::getDeleted, 0L));
        return count == null ? 0L : count;
    }

    public void markRead(Long notificationId, Long userId) {
        Notification row = requireOwn(notificationId, userId);
        if (row.getReadFlag() != null && row.getReadFlag() == 1) {
            return;
        }
        Notification patch = new Notification();
        patch.setId(notificationId);
        patch.setReadFlag(1);
        notificationMapper.updateById(patch);
    }

    public int markAllRead(Long userId) {
        int updated = notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getReadFlag, 0)
                .eq(Notification::getDeleted, 0L)
                .set(Notification::getReadFlag, 1));
        auditService.record(userId, "NOTIFICATION_READ_ALL", "NOTIFICATION", null,
                Map.of("updated", updated));
        return updated;
    }

    public void delete(Long notificationId, Long userId) {
        requireOwn(notificationId, userId);
        Notification patch = new Notification();
        patch.setId(notificationId);
        patch.setDeleted(notificationId);
        notificationMapper.updateById(patch);
        auditService.record(userId, "NOTIFICATION_DELETE", "NOTIFICATION", notificationId, Map.of());
    }

    private Notification requireOwn(Long notificationId, Long userId) {
        Notification row = notificationMapper.selectById(notificationId);
        if (row == null || (row.getDeleted() != null && row.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "通知不存在或已删除");
        }
        if (!row.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该通知");
        }
        return row;
    }

    private NotificationResponse toResponse(Notification row) {
        return new NotificationResponse(row.getId(), row.getNotifyType(), row.getTitle(), row.getContent(),
                row.getBusinessType(), row.getBusinessId(),
                row.getReadFlag() != null && row.getReadFlag() == 1, row.getCreatedAt());
    }

    private String clip(String title) {
        String text = title == null ? "站内通知" : title;
        return text.length() > MAX_TITLE_LENGTH ? text.substring(0, MAX_TITLE_LENGTH) : text;
    }
}
