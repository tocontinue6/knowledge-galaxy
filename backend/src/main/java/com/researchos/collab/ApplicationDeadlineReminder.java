package com.researchos.collab;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.collab.mapper.GroupApplicationMapper;
import com.researchos.collab.mapper.ResearchGroupMapper;
import com.researchos.notification.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 小组加入申请审核时限提醒：临近截止或已超时的待审核申请，提醒导师及时处理。
 * 仅提醒，不自动批准或拒绝；每条申请只提醒一次（reminded_at 标记）。
 */
@Component
public class ApplicationDeadlineReminder {

    private static final Logger log = LoggerFactory.getLogger(ApplicationDeadlineReminder.class);
    private static final int BATCH_LIMIT = 200;
    private static final DateTimeFormatter DEADLINE_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final GroupApplicationMapper applicationMapper;
    private final ResearchGroupMapper groupMapper;
    private final NotificationService notificationService;

    public ApplicationDeadlineReminder(GroupApplicationMapper applicationMapper,
                                       ResearchGroupMapper groupMapper,
                                       NotificationService notificationService) {
        this.applicationMapper = applicationMapper;
        this.groupMapper = groupMapper;
        this.notificationService = notificationService;
    }

    @Scheduled(fixedDelayString = "${app.group.reminder-interval-ms:3600000}", initialDelay = 60000)
    public void remindPendingApplications() {
        LocalDateTime now = LocalDateTime.now();
        List<GroupApplication> applications = applicationMapper.selectList(
                new LambdaQueryWrapper<GroupApplication>()
                        .eq(GroupApplication::getStatus, "PENDING")
                        .eq(GroupApplication::getDeleted, 0L)
                        .isNotNull(GroupApplication::getDeadlineAt)
                        .le(GroupApplication::getDeadlineAt, now.plusDays(1))
                        .isNull(GroupApplication::getRemindedAt)
                        .orderByAsc(GroupApplication::getDeadlineAt)
                        .last("LIMIT " + BATCH_LIMIT));
        int reminded = 0;
        for (GroupApplication application : applications) {
            ResearchGroup group = groupMapper.selectById(application.getGroupId());
            if (group == null || (group.getDeleted() != null && group.getDeleted() != 0L)
                    || !"ACTIVE".equals(group.getStatus())) {
                markReminded(application.getId(), now);
                continue;
            }
            boolean overdue = application.getDeadlineAt().isBefore(now);
            String state = overdue
                    ? "已超过审核时限（" + DEADLINE_FORMAT.format(application.getDeadlineAt()) + "）"
                    : "将于 " + DEADLINE_FORMAT.format(application.getDeadlineAt()) + " 到达审核时限";
            notificationService.notify(group.getMentorId(), NotificationService.TYPE_SYSTEM,
                    "加入申请审核时限提醒",
                    "「" + safe(application.getName()) + "」申请加入小组「" + group.getName() + "」，"
                            + state + "，请及时处理。",
                    NotificationService.BUSINESS_APPLICATION, application.getId());
            markReminded(application.getId(), now);
            reminded++;
        }
        if (reminded > 0) {
            log.info("小组申请审核时限提醒已发送 {} 条", reminded);
        }
    }

    private void markReminded(Long applicationId, LocalDateTime now) {
        GroupApplication patch = new GroupApplication();
        patch.setId(applicationId);
        patch.setRemindedAt(now);
        applicationMapper.updateById(patch);
    }

    private String safe(String value) {
        return value == null ? "申请人" : value;
    }
}
