package com.researchos.collab;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.collab.dto.AnnouncementCreateRequest;
import com.researchos.collab.dto.AnnouncementReadStatusResponse;
import com.researchos.collab.dto.AnnouncementReaderResponse;
import com.researchos.collab.dto.AnnouncementResponse;
import com.researchos.collab.dto.AnnouncementUpdateRequest;
import com.researchos.collab.dto.ApplicationReviewRequest;
import com.researchos.collab.dto.DiscussionCreateRequest;
import com.researchos.collab.dto.DiscussionResponse;
import com.researchos.collab.dto.ExitRequestReviewRequest;
import com.researchos.collab.dto.GroupApplicationCreateRequest;
import com.researchos.collab.dto.GroupApplicationResponse;
import com.researchos.collab.dto.GroupCreateRequest;
import com.researchos.collab.dto.GroupExitRequestCreateRequest;
import com.researchos.collab.dto.GroupExitRequestResponse;
import com.researchos.collab.dto.GroupMemberResponse;
import com.researchos.collab.dto.GroupPaperCreateRequest;
import com.researchos.collab.dto.GroupPaperResponse;
import com.researchos.collab.dto.GroupResponse;
import com.researchos.collab.dto.GroupUpdateRequest;
import com.researchos.collab.mapper.GroupAnnouncementMapper;
import com.researchos.collab.mapper.GroupAnnouncementReadMapper;
import com.researchos.collab.mapper.GroupApplicationMapper;
import com.researchos.collab.mapper.GroupDiscussionMapper;
import com.researchos.collab.mapper.GroupExitRequestMapper;
import com.researchos.collab.mapper.GroupMemberMapper;
import com.researchos.collab.mapper.GroupPaperMapper;
import com.researchos.collab.mapper.ResearchGroupMapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.config.ConfigService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.notification.NotificationService;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 科研小组用例：发现、管理、成员、申请、退出申请、共享文献、讨论、公告与公告已读。
 * 权限锚点是 group.mentor_id（导师）与 biz_group_member 的 ACTIVE 成员行，
 * 管理员可跨组管理；所有查询显式带 deleted = 0。
 * 小组数量上限、成员上限与申请审核时限来自平台参数（ConfigService）。
 */
@Service
public class CollabService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int DEFAULT_MAX_MEMBERS = 20;
    private static final String ROLE_ADMIN = "ADMIN";
    private static final String MEMBER_LEADER = "LEADER";
    private static final String MEMBER_NORMAL = "MEMBER";
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String VISIBILITY_PUBLIC = "PUBLIC";
    private static final String VISIBILITY_PRIVATE = "PRIVATE";
    private static final String RECRUIT_OPEN = "OPEN";
    private static final String RECRUIT_CLOSED = "CLOSED";
    private static final String APPLICATION_PENDING = "PENDING";
    private static final String APPLICATION_APPROVED = "APPROVED";
    private static final String APPLICATION_REJECTED = "REJECTED";
    private static final String EXIT_PENDING = "PENDING";
    private static final String EXIT_APPROVED = "APPROVED";
    private static final String EXIT_REJECTED = "REJECTED";
    /** 退出申请通过后成员行的状态，配合 deleted = 本行 id 一起表达「已退出」 */
    private static final String MEMBER_STATUS_LEFT = "LEFT";
    private static final Set<String> VISIBILITY_VALUES = Set.of(VISIBILITY_PUBLIC, VISIBILITY_PRIVATE);
    private static final Set<String> RECRUIT_VALUES = Set.of(RECRUIT_OPEN, RECRUIT_CLOSED);
    private static final Set<String> APPLICATION_VALUES =
            Set.of(APPLICATION_PENDING, APPLICATION_APPROVED, APPLICATION_REJECTED);
    private static final Set<String> EXIT_VALUES = Set.of(EXIT_PENDING, EXIT_APPROVED, EXIT_REJECTED);
    private static final int DISCUSSION_NOTIFY_PREVIEW = 80;
    /** 解散级联时给成员准备的个人文献库项目名 */
    private static final String PERSONAL_LIBRARY_NAME = "个人文献库";
    private static final String PROJECT_STATUS_ACTIVE = "ACTIVE";
    private static final String READING_STATUS_UNREAD = "UNREAD";

    private final ResearchGroupMapper groupMapper;
    private final GroupMemberMapper memberMapper;
    private final GroupApplicationMapper applicationMapper;
    private final GroupExitRequestMapper exitRequestMapper;
    private final GroupPaperMapper groupPaperMapper;
    private final GroupDiscussionMapper discussionMapper;
    private final GroupAnnouncementMapper announcementMapper;
    private final GroupAnnouncementReadMapper announcementReadMapper;
    private final SysUserMapper userMapper;
    private final PaperMapper paperMapper;
    private final PaperService paperService;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final ProjectMapper projectMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final ConfigService configService;

    public CollabService(ResearchGroupMapper groupMapper, GroupMemberMapper memberMapper,
                         GroupApplicationMapper applicationMapper, GroupExitRequestMapper exitRequestMapper,
                         GroupPaperMapper groupPaperMapper, GroupDiscussionMapper discussionMapper,
                         GroupAnnouncementMapper announcementMapper,
                         GroupAnnouncementReadMapper announcementReadMapper,
                         SysUserMapper userMapper, PaperMapper paperMapper, PaperService paperService,
                         NotificationService notificationService, AuditService auditService,
                         ProjectMapper projectMapper, ProjectPaperMapper projectPaperMapper,
                         ConfigService configService) {
        this.groupMapper = groupMapper;
        this.memberMapper = memberMapper;
        this.applicationMapper = applicationMapper;
        this.exitRequestMapper = exitRequestMapper;
        this.groupPaperMapper = groupPaperMapper;
        this.discussionMapper = discussionMapper;
        this.announcementMapper = announcementMapper;
        this.announcementReadMapper = announcementReadMapper;
        this.userMapper = userMapper;
        this.paperMapper = paperMapper;
        this.paperService = paperService;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.projectMapper = projectMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.configService = configService;
    }

    // ------------------------------------------------------------------ 小组

    public PageResult<GroupResponse> discover(String keyword, Long userId, String roleCode,
                                              int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        LambdaQueryWrapper<ResearchGroup> wrapper = new LambdaQueryWrapper<ResearchGroup>()
                .eq(ResearchGroup::getVisibility, VISIBILITY_PUBLIC)
                .eq(ResearchGroup::getStatus, STATUS_ACTIVE)
                .eq(ResearchGroup::getDeleted, 0L);
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            wrapper.and(w -> w.like(ResearchGroup::getName, trimmed)
                    .or().like(ResearchGroup::getDescription, trimmed)
                    .or().like(ResearchGroup::getResearchFields, trimmed));
        }
        wrapper.orderByDesc(ResearchGroup::getId);
        Page<ResearchGroup> page = groupMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        return new PageResult<>(toGroupResponses(page.getRecords(), userId, roleCode),
                page.getTotal(), safePageNum, safePageSize);
    }

    public PageResult<GroupResponse> mine(Long userId, String roleCode, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        List<Long> joinedIds = memberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                        .eq(GroupMember::getUserId, userId)
                        .eq(GroupMember::getStatus, STATUS_ACTIVE)
                        .eq(GroupMember::getDeleted, 0L))
                .stream().map(GroupMember::getGroupId).distinct().toList();
        LambdaQueryWrapper<ResearchGroup> wrapper = new LambdaQueryWrapper<ResearchGroup>()
                .eq(ResearchGroup::getDeleted, 0L);
        if (joinedIds.isEmpty()) {
            wrapper.eq(ResearchGroup::getMentorId, userId);
        } else {
            wrapper.and(w -> w.eq(ResearchGroup::getMentorId, userId)
                    .or().in(ResearchGroup::getId, joinedIds));
        }
        wrapper.orderByDesc(ResearchGroup::getId);
        Page<ResearchGroup> page = groupMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        return new PageResult<>(toGroupResponses(page.getRecords(), userId, roleCode),
                page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public GroupResponse create(Long userId, String roleCode, GroupCreateRequest request) {
        SysUser user = requireUser(userId);
        boolean mentorVerified = user.getMentorVerified() != null && user.getMentorVerified() == 1;
        if (!mentorVerified && !ROLE_ADMIN.equals(roleCode)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅认证导师或管理员可创建科研小组");
        }
        int maxPerMentor = configService.maxPerMentor();
        Long owned = groupMapper.selectCount(new LambdaQueryWrapper<ResearchGroup>()
                .eq(ResearchGroup::getMentorId, userId)
                .eq(ResearchGroup::getStatus, STATUS_ACTIVE)
                .eq(ResearchGroup::getDeleted, 0L));
        if (owned != null && owned >= maxPerMentor) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "每位导师最多创建 " + maxPerMentor + " 个进行中的科研小组，请先解散不需要的小组");
        }
        ResearchGroup group = new ResearchGroup();
        group.setName(request.name().trim());
        group.setMentorId(userId);
        group.setDescription(request.description());
        group.setResearchFields(request.researchFields());
        group.setKeywords(request.keywords() == null ? null : JsonUtils.toJson(request.keywords()));
        group.setRecruitStatus(normalizeRecruitStatus(request.recruitStatus()));
        group.setRecruitCount(request.recruitCount() == null ? 0 : request.recruitCount());
        group.setRecruitRequirements(request.recruitRequirements());
        group.setTeamFeatures(request.teamFeatures());
        group.setAchievements(request.achievements());
        group.setMentorIntro(request.mentorIntro());
        group.setVisibility(normalizeVisibility(request.visibility()));
        group.setMaxMembers(request.maxMembers() == null ? DEFAULT_MAX_MEMBERS : request.maxMembers());
        group.setStatus(STATUS_ACTIVE);
        group.setCreatedBy(userId);
        group.setUpdatedBy(userId);
        groupMapper.insert(group);

        insertMember(group.getId(), userId, MEMBER_LEADER);
        auditService.record(userId, "GROUP_CREATE", "GROUP", group.getId(), Map.of("name", group.getName()));
        return toResponse(groupMapper.selectById(group.getId()), userId, roleCode);
    }

    public GroupResponse get(Long groupId, Long userId, String roleCode) {
        ResearchGroup group = requireViewable(groupId, userId, roleCode);
        return toResponse(group, userId, roleCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public GroupResponse update(Long groupId, Long userId, String roleCode, GroupUpdateRequest request) {
        ResearchGroup group = requireGroup(groupId);
        requireManagerOrLeader(group, userId, roleCode);

        ResearchGroup patch = new ResearchGroup();
        patch.setId(groupId);
        patch.setName(request.name().trim());
        patch.setDescription(request.description());
        patch.setResearchFields(request.researchFields());
        if (request.keywords() != null) {
            patch.setKeywords(JsonUtils.toJson(request.keywords()));
        }
        if (request.recruitStatus() != null && !request.recruitStatus().isBlank()) {
            patch.setRecruitStatus(normalizeRecruitStatus(request.recruitStatus()));
        }
        patch.setRecruitCount(request.recruitCount());
        patch.setRecruitRequirements(request.recruitRequirements());
        patch.setTeamFeatures(request.teamFeatures());
        patch.setAchievements(request.achievements());
        patch.setMentorIntro(request.mentorIntro());
        if (request.visibility() != null && !request.visibility().isBlank()) {
            patch.setVisibility(normalizeVisibility(request.visibility()));
        }
        patch.setMaxMembers(request.maxMembers());
        patch.setUpdatedBy(userId);
        groupMapper.updateById(patch);

        auditService.record(userId, "GROUP_UPDATE", "GROUP", groupId, Map.of("name", patch.getName()));
        return get(groupId, userId, roleCode);
    }

    /**
     * 解散小组并级联转移共享文献。
     * 顺序：先固化 ACTIVE 成员与共享文献清单 → 逐成员准备「个人文献库」并幂等写入 biz_project_paper
     * → 成员关系置 LEFT 并软删 → 软删小组 → 通知全体成员。公告与讨论不做删除，库中保留只读形态。
     * 幂等：重复解散时 requireGroup 已因软删而 404；重复链接由 (project_id, paper_id) 存在性判断跳过。
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long groupId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);

        List<GroupMember> members = activeMembers(groupId);
        List<Long> memberIds = members.stream()
                .map(GroupMember::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        List<Long> paperIds = activeGroupPaperIds(groupId);

        int transferred = 0;
        for (Long memberId : memberIds) {
            Long libraryId = ensurePersonalLibrary(memberId);
            for (Long paperId : paperIds) {
                if (linkPaperToProject(libraryId, paperId, memberId)) {
                    transferred++;
                }
            }
        }

        for (GroupMember member : members) {
            GroupMember memberPatch = new GroupMember();
            memberPatch.setId(member.getId());
            memberPatch.setStatus(MEMBER_STATUS_LEFT);
            memberPatch.setDeleted(member.getId());
            memberMapper.updateById(memberPatch);
        }

        ResearchGroup patch = new ResearchGroup();
        patch.setId(groupId);
        patch.setDeleted(groupId);
        patch.setUpdatedBy(userId);
        groupMapper.updateById(patch);

        notificationService.notifyAll(memberIds, NotificationService.TYPE_SYSTEM,
                "科研小组已解散", "小组「" + group.getName() + "」已解散，共享文献已转入个人文献库。",
                NotificationService.BUSINESS_GROUP, groupId);

        Map<String, Object> detail = new HashMap<>();
        detail.put("name", group.getName());
        detail.put("memberCount", memberIds.size());
        detail.put("paperCount", paperIds.size());
        detail.put("linkTransferred", transferred);
        auditService.record(userId, "GROUP_DELETE", "GROUP", groupId, detail);
    }

    // ---------------------------------------------------------------- 成员

    public List<GroupMemberResponse> members(Long groupId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        List<GroupMember> members = activeMembers(groupId);
        Map<Long, String> names = userNames(members.stream().map(GroupMember::getUserId).toList());
        return members.stream()
                .map(m -> new GroupMemberResponse(m.getId(), m.getGroupId(), m.getUserId(),
                        names.getOrDefault(m.getUserId(), "未知成员"), m.getMemberRole(), m.getStatus(),
                        m.getJoinedAt()))
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeMember(Long groupId, Long targetUserId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        if (Objects.equals(targetUserId, group.getMentorId())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "不能移除小组导师");
        }
        GroupMember member = findActiveMember(groupId, targetUserId);
        if (member == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "该用户不在小组中");
        }
        GroupMember patch = new GroupMember();
        patch.setId(member.getId());
        patch.setDeleted(member.getId());
        memberMapper.updateById(patch);
        auditService.record(userId, "GROUP_MEMBER_REMOVE", "GROUP", groupId,
                Map.of("memberId", targetUserId));
        notificationService.notify(targetUserId, NotificationService.TYPE_SYSTEM,
                "已被移出科研小组", "你已被移出小组「" + group.getName() + "」。",
                NotificationService.BUSINESS_GROUP, groupId);
    }

    // ------------------------------------------------------------ 退出申请

    @Transactional(rollbackFor = Exception.class)
    public GroupExitRequestResponse submitExitRequest(Long groupId, Long userId, String roleCode,
                                                      GroupExitRequestCreateRequest request) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        if (Objects.equals(group.getMentorId(), userId)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "导师不能申请退出自己的小组");
        }
        Long pending = exitRequestMapper.selectCount(new LambdaQueryWrapper<GroupExitRequest>()
                .eq(GroupExitRequest::getGroupId, groupId)
                .eq(GroupExitRequest::getUserId, userId)
                .eq(GroupExitRequest::getStatus, EXIT_PENDING)
                .eq(GroupExitRequest::getDeleted, 0L));
        if (pending != null && pending > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "你已提交退出申请，请等待导师审核");
        }
        GroupExitRequest row = new GroupExitRequest();
        row.setGroupId(groupId);
        row.setUserId(userId);
        row.setReason(request == null || request.reason() == null ? null : request.reason().trim());
        row.setStatus(EXIT_PENDING);
        exitRequestMapper.insert(row);

        SysUser applicant = requireUser(userId);
        String reason = row.getReason();
        notificationService.notify(group.getMentorId(), NotificationService.TYPE_GROUP_EXIT,
                "新的退出小组申请",
                "成员「" + applicant.getDisplayName() + "」申请退出小组「" + group.getName() + "」"
                        + (reason == null || reason.isEmpty() ? "。" : "，原因：" + reason),
                NotificationService.BUSINESS_GROUP, groupId);
        notificationService.notify(userId, NotificationService.TYPE_GROUP_EXIT,
                "退出申请已提交",
                "你已提交退出小组「" + group.getName() + "」的申请，等待导师审核。",
                NotificationService.BUSINESS_GROUP, groupId);
        auditService.record(userId, "GROUP_EXIT_APPLY", "GROUP_EXIT_REQUEST", row.getId(),
                Map.of("groupId", groupId));
        return toExitRequestResponse(exitRequestMapper.selectById(row.getId()));
    }

    public PageResult<GroupExitRequestResponse> exitRequests(Long groupId, Long userId, String roleCode,
                                                             String status, int pageNum, int pageSize) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        LambdaQueryWrapper<GroupExitRequest> wrapper = new LambdaQueryWrapper<GroupExitRequest>()
                .eq(GroupExitRequest::getGroupId, groupId)
                .eq(GroupExitRequest::getDeleted, 0L);
        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toUpperCase();
            if (!EXIT_VALUES.contains(normalized)) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的退出申请状态：" + status);
            }
            wrapper.eq(GroupExitRequest::getStatus, normalized);
        }
        wrapper.orderByDesc(GroupExitRequest::getId);
        Page<GroupExitRequest> page =
                exitRequestMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<GroupExitRequestResponse> records = page.getRecords().stream()
                .map(this::toExitRequestResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public PageResult<GroupExitRequestResponse> myExitRequests(Long userId, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<GroupExitRequest> page = exitRequestMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<GroupExitRequest>()
                        .eq(GroupExitRequest::getUserId, userId)
                        .eq(GroupExitRequest::getDeleted, 0L)
                        .orderByDesc(GroupExitRequest::getId));
        List<GroupExitRequestResponse> records = page.getRecords().stream()
                .map(this::toExitRequestResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public GroupExitRequestResponse approveExitRequest(Long groupId, Long requestId, Long userId,
                                                       String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        GroupExitRequest request = requireExitRequest(groupId, requestId);
        if (!EXIT_PENDING.equals(request.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该退出申请已审核，不能重复处理");
        }
        GroupMember member = findActiveMember(groupId, request.getUserId());
        if (member == null) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该成员已不在小组中");
        }
        GroupMember memberPatch = new GroupMember();
        memberPatch.setId(member.getId());
        memberPatch.setStatus(MEMBER_STATUS_LEFT);
        memberPatch.setDeleted(member.getId());
        memberMapper.updateById(memberPatch);

        GroupExitRequest patch = new GroupExitRequest();
        patch.setId(requestId);
        patch.setStatus(EXIT_APPROVED);
        patch.setReviewedBy(userId);
        patch.setReviewedAt(LocalDateTime.now());
        exitRequestMapper.updateById(patch);

        notificationService.notify(request.getUserId(), NotificationService.TYPE_SYSTEM,
                "退出申请已通过", "你已退出小组「" + group.getName() + "」，组内内容不再可见。",
                NotificationService.BUSINESS_GROUP, groupId);
        auditService.record(userId, "GROUP_EXIT_APPROVE", "GROUP_EXIT_REQUEST", requestId,
                Map.of("groupId", groupId, "userId", request.getUserId()));
        return toExitRequestResponse(exitRequestMapper.selectById(requestId));
    }

    @Transactional(rollbackFor = Exception.class)
    public GroupExitRequestResponse rejectExitRequest(Long groupId, Long requestId, Long userId,
                                                      String roleCode, ExitRequestReviewRequest request) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        GroupExitRequest row = requireExitRequest(groupId, requestId);
        if (!EXIT_PENDING.equals(row.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该退出申请已审核，不能重复处理");
        }
        String rejectReason = request == null || request.rejectReason() == null
                ? null : request.rejectReason().trim();
        if (rejectReason == null || rejectReason.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请填写驳回说明");
        }
        GroupExitRequest patch = new GroupExitRequest();
        patch.setId(requestId);
        patch.setStatus(EXIT_REJECTED);
        patch.setRejectReason(rejectReason);
        patch.setReviewedBy(userId);
        patch.setReviewedAt(LocalDateTime.now());
        exitRequestMapper.updateById(patch);

        notificationService.notify(row.getUserId(), NotificationService.TYPE_SYSTEM,
                "退出申请未通过", "你退出小组「" + group.getName() + "」的申请未通过：" + rejectReason,
                NotificationService.BUSINESS_GROUP, groupId);
        auditService.record(userId, "GROUP_EXIT_REJECT", "GROUP_EXIT_REQUEST", requestId,
                Map.of("groupId", groupId, "userId", row.getUserId()));
        return toExitRequestResponse(exitRequestMapper.selectById(requestId));
    }

    // ---------------------------------------------------------------- 申请

    @Transactional(rollbackFor = Exception.class)
    public GroupApplicationResponse apply(Long groupId, Long userId, GroupApplicationCreateRequest request) {
        ResearchGroup group = requireGroup(groupId);
        if (!VISIBILITY_PUBLIC.equals(group.getVisibility()) || !STATUS_ACTIVE.equals(group.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该小组暂不接受加入申请");
        }
        if (Objects.equals(group.getMentorId(), userId) || findActiveMember(groupId, userId) != null) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "你已是该小组成员");
        }
        Long pending = applicationMapper.selectCount(new LambdaQueryWrapper<GroupApplication>()
                .eq(GroupApplication::getGroupId, groupId)
                .eq(GroupApplication::getApplicantId, userId)
                .eq(GroupApplication::getStatus, APPLICATION_PENDING)
                .eq(GroupApplication::getDeleted, 0L));
        if (pending != null && pending > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "你已提交申请，请等待导师审核");
        }

        GroupApplication application = new GroupApplication();
        application.setGroupId(groupId);
        application.setApplicantId(userId);
        application.setName(request.name().trim());
        application.setMajor(request.major());
        application.setGrade(request.grade());
        application.setIntro(request.intro());
        application.setResearchExperience(request.researchExperience());
        application.setInterests(request.interests());
        application.setSkills(request.skills());
        application.setAttachmentUrl(request.attachmentUrl());
        application.setStatus(APPLICATION_PENDING);
        application.setDeadlineAt(LocalDateTime.now().plusDays(configService.applicationReviewDays()));
        applicationMapper.insert(application);

        notificationService.notify(group.getMentorId(), NotificationService.TYPE_GROUP_APPLICATION,
                "新的加入申请", "「" + application.getName() + "」申请加入小组「" + group.getName() + "」。",
                NotificationService.BUSINESS_APPLICATION, application.getId());
        auditService.record(userId, "GROUP_APPLY", "GROUP_APPLICATION", application.getId(),
                Map.of("groupId", groupId));
        return toApplicationResponse(applicationMapper.selectById(application.getId()));
    }

    public PageResult<GroupApplicationResponse> applications(Long groupId, Long userId, String roleCode,
                                                             String status, int pageNum, int pageSize) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        LambdaQueryWrapper<GroupApplication> wrapper = new LambdaQueryWrapper<GroupApplication>()
                .eq(GroupApplication::getGroupId, groupId)
                .eq(GroupApplication::getDeleted, 0L);
        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toUpperCase();
            if (!APPLICATION_VALUES.contains(normalized)) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的申请状态：" + status);
            }
            wrapper.eq(GroupApplication::getStatus, normalized);
        }
        wrapper.orderByDesc(GroupApplication::getId);
        Page<GroupApplication> page =
                applicationMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<GroupApplicationResponse> records = page.getRecords().stream()
                .map(this::toApplicationResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public GroupApplicationResponse approveApplication(Long groupId, Long applicationId, Long userId,
                                                       String roleCode, ApplicationReviewRequest request) {
        return reviewApplication(groupId, applicationId, userId, roleCode, true,
                request == null ? null : request.reason());
    }

    @Transactional(rollbackFor = Exception.class)
    public GroupApplicationResponse rejectApplication(Long groupId, Long applicationId, Long userId,
                                                      String roleCode, ApplicationReviewRequest request) {
        return reviewApplication(groupId, applicationId, userId, roleCode, false,
                request == null ? null : request.reason());
    }

    private GroupApplicationResponse reviewApplication(Long groupId, Long applicationId, Long userId,
                                                       String roleCode, boolean approve, String reason) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        GroupApplication application = applicationMapper.selectById(applicationId);
        if (application == null || (application.getDeleted() != null && application.getDeleted() != 0L)
                || !group.getId().equals(application.getGroupId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "申请不存在或已删除");
        }
        if (!APPLICATION_PENDING.equals(application.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该申请已审核，不能重复处理");
        }

        GroupApplication patch = new GroupApplication();
        patch.setId(applicationId);
        patch.setStatus(approve ? APPLICATION_APPROVED : APPLICATION_REJECTED);
        patch.setRejectReason(approve ? null : (reason == null ? "未通过导师审核" : reason.trim()));
        patch.setReviewedBy(userId);
        patch.setReviewedAt(LocalDateTime.now());

        if (approve) {
            if (findActiveMember(groupId, application.getApplicantId()) != null) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "申请人已是小组成员");
            }
            long memberCount = activeMembers(groupId).size();
            int limit = memberLimit(group);
            if (memberCount >= limit) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "小组成员已达人数上限（" + limit + " 人）");
            }
            insertMember(groupId, application.getApplicantId(), MEMBER_NORMAL);
            notificationService.notify(application.getApplicantId(), NotificationService.TYPE_GROUP_APPROVED,
                    "加入申请已通过", "你加入小组「" + group.getName() + "」的申请已通过。",
                    NotificationService.BUSINESS_GROUP, groupId);
        } else {
            notificationService.notify(application.getApplicantId(), NotificationService.TYPE_GROUP_REJECTED,
                    "加入申请未通过", "你加入小组「" + group.getName() + "」的申请未通过："
                            + patch.getRejectReason(),
                    NotificationService.BUSINESS_GROUP, groupId);
        }
        applicationMapper.updateById(patch);
        auditService.record(userId, approve ? "GROUP_APPLICATION_APPROVE" : "GROUP_APPLICATION_REJECT",
                "GROUP_APPLICATION", applicationId, Map.of("groupId", groupId));
        return toApplicationResponse(applicationMapper.selectById(applicationId));
    }

    // ------------------------------------------------------------ 共享文献

    public PageResult<GroupPaperResponse> papers(Long groupId, Long userId, String roleCode,
                                                 int pageNum, int pageSize) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<GroupPaper> page = groupPaperMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<GroupPaper>()
                        .eq(GroupPaper::getGroupId, groupId)
                        .eq(GroupPaper::getDeleted, 0L)
                        .orderByDesc(GroupPaper::getId));
        List<GroupPaperResponse> records = toPaperResponses(page.getRecords());
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public GroupPaperResponse sharePaper(Long groupId, Long userId, String roleCode,
                                         GroupPaperCreateRequest request) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        Paper paper = paperService.requireAccessible(request.paperId(), userId, roleCode);
        Long exists = groupPaperMapper.selectCount(new LambdaQueryWrapper<GroupPaper>()
                .eq(GroupPaper::getGroupId, groupId)
                .eq(GroupPaper::getPaperId, paper.getId())
                .eq(GroupPaper::getDeleted, 0L));
        if (exists != null && exists > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该文献已在小组共享中");
        }
        GroupPaper link = new GroupPaper();
        link.setGroupId(groupId);
        link.setPaperId(paper.getId());
        link.setSharedBy(userId);
        link.setNote(request.note());
        groupPaperMapper.insert(link);
        auditService.record(userId, "GROUP_PAPER_SHARE", "GROUP", groupId,
                Map.of("paperId", paper.getId()));
        return toPaperResponses(List.of(groupPaperMapper.selectById(link.getId()))).get(0);
    }

    @Transactional(rollbackFor = Exception.class)
    public void removePaper(Long groupId, Long linkId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        GroupPaper link = groupPaperMapper.selectById(linkId);
        if (link == null || (link.getDeleted() != null && link.getDeleted() != 0L)
                || !group.getId().equals(link.getGroupId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "共享记录不存在或已删除");
        }
        boolean manager = canManage(group, userId, roleCode);
        if (!manager && !Objects.equals(link.getSharedBy(), userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只有共享者或导师可撤销共享");
        }
        GroupPaper patch = new GroupPaper();
        patch.setId(linkId);
        patch.setDeleted(linkId);
        groupPaperMapper.updateById(patch);
        auditService.record(userId, "GROUP_PAPER_REMOVE", "GROUP", groupId, Map.of("linkId", linkId));
    }

    // ---------------------------------------------------------------- 讨论

    public List<DiscussionResponse> discussions(Long groupId, Long userId, String roleCode, Long paperId) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        List<GroupDiscussion> rows = discussionMapper.selectList(new LambdaQueryWrapper<GroupDiscussion>()
                .eq(GroupDiscussion::getGroupId, groupId)
                .eq(paperId != null, GroupDiscussion::getPaperId, paperId)
                .eq(GroupDiscussion::getDeleted, 0L)
                .orderByAsc(GroupDiscussion::getId));
        Map<Long, String> names = userNames(rows.stream().map(GroupDiscussion::getUserId).toList());
        return rows.stream()
                .map(row -> new DiscussionResponse(row.getId(), row.getGroupId(), row.getPaperId(),
                        row.getUserId(), names.getOrDefault(row.getUserId(), "未知成员"), row.getParentId(),
                        row.getContent(), row.getCreatedAt()))
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public DiscussionResponse createDiscussion(Long groupId, Long userId, String roleCode,
                                               DiscussionCreateRequest request) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        GroupDiscussion parent = null;
        if (request.parentId() != null) {
            parent = discussionMapper.selectById(request.parentId());
            if (parent == null || (parent.getDeleted() != null && parent.getDeleted() != 0L)
                    || !group.getId().equals(parent.getGroupId())) {
                throw new BusinessException(ResultCode.NOT_FOUND, "被回复的讨论不存在");
            }
        }
        String content = request.content().trim();
        if (content.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "讨论内容不能为空");
        }
        GroupDiscussion row = new GroupDiscussion();
        row.setGroupId(groupId);
        row.setPaperId(request.paperId());
        row.setUserId(userId);
        row.setParentId(request.parentId());
        row.setContent(content);
        discussionMapper.insert(row);

        String authorName = userNames(List.of(userId)).getOrDefault(userId, "成员");
        String preview = content.length() > DISCUSSION_NOTIFY_PREVIEW
                ? content.substring(0, DISCUSSION_NOTIFY_PREVIEW) + "…" : content;
        Set<Long> targets = new LinkedHashSet<>();
        if (!Objects.equals(group.getMentorId(), userId)) {
            targets.add(group.getMentorId());
        }
        if (parent != null && !Objects.equals(parent.getUserId(), userId)) {
            targets.add(parent.getUserId());
        }
        notificationService.notifyAll(targets, NotificationService.TYPE_GROUP_DISCUSSION,
                parent == null ? "小组新讨论" : "小组讨论有新回复",
                "「" + authorName + "」在小组「" + group.getName() + "」发言：" + preview,
                NotificationService.BUSINESS_GROUP, groupId);
        auditService.record(userId, "GROUP_DISCUSSION_CREATE", "GROUP", groupId,
                Map.of("discussionId", row.getId()));
        GroupDiscussion saved = discussionMapper.selectById(row.getId());
        return new DiscussionResponse(saved.getId(), saved.getGroupId(), saved.getPaperId(), userId,
                authorName, saved.getParentId(), saved.getContent(), saved.getCreatedAt());
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDiscussion(Long groupId, Long discussionId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        GroupDiscussion row = discussionMapper.selectById(discussionId);
        if (row == null || (row.getDeleted() != null && row.getDeleted() != 0L)
                || !group.getId().equals(row.getGroupId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "讨论不存在或已删除");
        }
        if (!Objects.equals(row.getUserId(), userId) && !canManage(group, userId, roleCode)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只有作者或导师可删除讨论");
        }
        GroupDiscussion patch = new GroupDiscussion();
        patch.setId(discussionId);
        patch.setDeleted(discussionId);
        discussionMapper.updateById(patch);
        auditService.record(userId, "GROUP_DISCUSSION_DELETE", "GROUP", groupId,
                Map.of("discussionId", discussionId));
    }

    // ---------------------------------------------------------------- 公告

    public List<AnnouncementResponse> announcements(Long groupId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        List<GroupAnnouncement> rows = announcementMapper.selectList(
                new LambdaQueryWrapper<GroupAnnouncement>()
                        .eq(GroupAnnouncement::getGroupId, groupId)
                        .eq(GroupAnnouncement::getDeleted, 0L)
                        .orderByDesc(GroupAnnouncement::getPinned)
                        .orderByDesc(GroupAnnouncement::getId));
        Map<Long, String> names = userNames(rows.stream().map(GroupAnnouncement::getPublishedBy).toList());
        List<Long> announcementIds = rows.stream().map(GroupAnnouncement::getId).toList();
        List<GroupAnnouncementRead> reads = announcementIds.isEmpty() ? List.of()
                : announcementReadMapper.selectList(new LambdaQueryWrapper<GroupAnnouncementRead>()
                        .in(GroupAnnouncementRead::getAnnouncementId, announcementIds)
                        .eq(GroupAnnouncementRead::getDeleted, 0L));
        Map<Long, Long> readCounts = new HashMap<>();
        Set<Long> readByMe = new LinkedHashSet<>();
        for (GroupAnnouncementRead read : reads) {
            readCounts.merge(read.getAnnouncementId(), 1L, Long::sum);
            if (Objects.equals(read.getUserId(), userId)) {
                readByMe.add(read.getAnnouncementId());
            }
        }
        return rows.stream()
                .map(row -> toAnnouncementResponse(row, names, readByMe.contains(row.getId()),
                        readCounts.getOrDefault(row.getId(), 0L)))
                .toList();
    }

    /**
     * 标记公告已读：幂等 upsert，(announcement_id, user_id) 已存在时直接返回，
     * 不重复写行也不刷新 read_at，保证「首次阅读时间」语义稳定。
     */
    @Transactional(rollbackFor = Exception.class)
    public void markAnnouncementRead(Long groupId, Long announcementId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireMember(group, userId, roleCode);
        requireAnnouncement(groupId, announcementId);
        Long exists = announcementReadMapper.selectCount(new LambdaQueryWrapper<GroupAnnouncementRead>()
                .eq(GroupAnnouncementRead::getAnnouncementId, announcementId)
                .eq(GroupAnnouncementRead::getUserId, userId)
                .eq(GroupAnnouncementRead::getDeleted, 0L));
        if (exists != null && exists > 0) {
            return;
        }
        GroupAnnouncementRead row = new GroupAnnouncementRead();
        row.setAnnouncementId(announcementId);
        row.setUserId(userId);
        row.setReadAt(LocalDateTime.now());
        announcementReadMapper.insert(row);
    }

    public AnnouncementReadStatusResponse announcementReadStatus(Long groupId, Long announcementId,
                                                                 Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        requireAnnouncement(groupId, announcementId);
        List<GroupAnnouncementRead> reads = announcementReadMapper.selectList(
                new LambdaQueryWrapper<GroupAnnouncementRead>()
                        .eq(GroupAnnouncementRead::getAnnouncementId, announcementId)
                        .eq(GroupAnnouncementRead::getDeleted, 0L)
                        .orderByAsc(GroupAnnouncementRead::getId));
        List<GroupMember> members = activeMembers(groupId);
        Set<Long> memberIds = new LinkedHashSet<>();
        members.forEach(member -> memberIds.add(member.getUserId()));
        Set<Long> readerIds = new LinkedHashSet<>();
        reads.forEach(read -> readerIds.add(read.getUserId()));
        Map<Long, String> names = userNames(reads.stream().map(GroupAnnouncementRead::getUserId).toList());
        List<AnnouncementReaderResponse> readers = reads.stream()
                .map(read -> new AnnouncementReaderResponse(read.getUserId(),
                        names.getOrDefault(read.getUserId(), "未知成员"), read.getReadAt()))
                .toList();
        long unreadCount = memberIds.stream().filter(id -> !readerIds.contains(id)).count();
        return new AnnouncementReadStatusResponse(announcementId, readers.size(), unreadCount,
                memberIds.size(), readers);
    }

    @Transactional(rollbackFor = Exception.class)
    public AnnouncementResponse createAnnouncement(Long groupId, Long userId, String roleCode,
                                                   AnnouncementCreateRequest request) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        GroupAnnouncement row = new GroupAnnouncement();
        row.setGroupId(groupId);
        row.setTitle(request.title().trim());
        row.setContent(request.content());
        row.setPinned(request.pinned() != null && request.pinned() ? 1 : 0);
        row.setPublishedBy(userId);
        announcementMapper.insert(row);

        List<Long> targets = activeMembers(groupId).stream()
                .map(GroupMember::getUserId)
                .filter(id -> !id.equals(userId))
                .toList();
        notificationService.notifyAll(targets, NotificationService.TYPE_GROUP_ANNOUNCEMENT,
                "小组公告：" + row.getTitle(),
                "小组「" + group.getName() + "」发布了新公告：" + row.getTitle(),
                NotificationService.BUSINESS_GROUP, groupId);
        auditService.record(userId, "GROUP_ANNOUNCEMENT_CREATE", "GROUP", groupId,
                Map.of("announcementId", row.getId()));
        return toAnnouncementResponse(announcementMapper.selectById(row.getId()),
                userNames(List.of(userId)), false, 0L);
    }

    @Transactional(rollbackFor = Exception.class)
    public AnnouncementResponse updateAnnouncement(Long groupId, Long announcementId, Long userId,
                                                   String roleCode, AnnouncementUpdateRequest request) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        GroupAnnouncement row = requireAnnouncement(groupId, announcementId);
        GroupAnnouncement patch = new GroupAnnouncement();
        patch.setId(row.getId());
        patch.setTitle(request.title().trim());
        patch.setContent(request.content());
        patch.setPinned(request.pinned() != null && request.pinned() ? 1 : 0);
        announcementMapper.updateById(patch);
        auditService.record(userId, "GROUP_ANNOUNCEMENT_UPDATE", "GROUP", groupId,
                Map.of("announcementId", announcementId));
        return toAnnouncementResponse(announcementMapper.selectById(announcementId),
                userNames(List.of(row.getPublishedBy())), false, 0L);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteAnnouncement(Long groupId, Long announcementId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        requireManager(group, userId, roleCode);
        requireAnnouncement(groupId, announcementId);
        GroupAnnouncement patch = new GroupAnnouncement();
        patch.setId(announcementId);
        patch.setDeleted(announcementId);
        announcementMapper.updateById(patch);
        auditService.record(userId, "GROUP_ANNOUNCEMENT_DELETE", "GROUP", groupId,
                Map.of("announcementId", announcementId));
    }

    // ---------------------------------------------------------------- 内部

    private ResearchGroup requireGroup(Long groupId) {
        ResearchGroup group = groupMapper.selectById(groupId);
        if (group == null || (group.getDeleted() != null && group.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "科研小组不存在或已解散");
        }
        return group;
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null || (user.getDeleted() != null && user.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    /** 详情可见性：管理员、导师、成员，或公开小组 */
    private ResearchGroup requireViewable(Long groupId, Long userId, String roleCode) {
        ResearchGroup group = requireGroup(groupId);
        if (canManage(group, userId, roleCode) || findActiveMember(groupId, userId) != null) {
            return group;
        }
        if (VISIBILITY_PUBLIC.equals(group.getVisibility()) && STATUS_ACTIVE.equals(group.getStatus())) {
            return group;
        }
        throw new BusinessException(ResultCode.FORBIDDEN, "该小组为私密小组，仅成员可见");
    }

    /** 成员内容可见性：管理员、导师或 ACTIVE 成员 */
    private ResearchGroup requireMember(ResearchGroup group, Long userId, String roleCode) {
        if (canManage(group, userId, roleCode) || findActiveMember(group.getId(), userId) != null) {
            return group;
        }
        throw new BusinessException(ResultCode.FORBIDDEN, "仅小组成员可访问该内容");
    }

    private boolean canManage(ResearchGroup group, Long userId, String roleCode) {
        return ROLE_ADMIN.equals(roleCode) || Objects.equals(group.getMentorId(), userId);
    }

    private void requireManager(ResearchGroup group, Long userId, String roleCode) {
        if (!canManage(group, userId, roleCode)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅小组导师或管理员可执行该操作");
        }
    }

    /** 小组资料编辑允许导师、管理员与组长 */
    private void requireManagerOrLeader(ResearchGroup group, Long userId, String roleCode) {
        if (canManage(group, userId, roleCode)) {
            return;
        }
        GroupMember member = findActiveMember(group.getId(), userId);
        if (member == null || !MEMBER_LEADER.equals(member.getMemberRole())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅小组导师或组长可编辑小组资料");
        }
    }

    private GroupMember findActiveMember(Long groupId, Long userId) {
        List<GroupMember> rows = memberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getUserId, userId)
                .eq(GroupMember::getStatus, STATUS_ACTIVE)
                .eq(GroupMember::getDeleted, 0L)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<GroupMember> activeMembers(Long groupId) {
        return memberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getStatus, STATUS_ACTIVE)
                .eq(GroupMember::getDeleted, 0L)
                .orderByAsc(GroupMember::getId));
    }

    private void insertMember(Long groupId, Long userId, String memberRole) {
        GroupMember member = new GroupMember();
        member.setGroupId(groupId);
        member.setUserId(userId);
        member.setMemberRole(memberRole);
        member.setStatus(STATUS_ACTIVE);
        member.setJoinedAt(LocalDateTime.now());
        memberMapper.insert(member);
    }

    /** 有效成员上限：小组自身上限与平台参数上限取小，任一被调低都立即生效 */
    private int memberLimit(ResearchGroup group) {
        int groupLimit = group.getMaxMembers() == null ? DEFAULT_MAX_MEMBERS : group.getMaxMembers();
        return Math.min(groupLimit, configService.maxMembers());
    }

    /** 小组共享文献中仍然有效的文献 id（排除已撤销共享与已删除文献） */
    private List<Long> activeGroupPaperIds(Long groupId) {
        List<Long> paperIds = groupPaperMapper.selectList(new LambdaQueryWrapper<GroupPaper>()
                        .eq(GroupPaper::getGroupId, groupId)
                        .eq(GroupPaper::getDeleted, 0L)
                        .orderByAsc(GroupPaper::getId))
                .stream().map(GroupPaper::getPaperId).distinct().toList();
        if (paperIds.isEmpty()) {
            return List.of();
        }
        return paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                        .in(Paper::getId, paperIds)
                        .eq(Paper::getDeleted, 0L))
                .stream().map(Paper::getId).toList();
    }

    /** 成员的「个人文献库」项目：不存在时创建，返回项目 id */
    private Long ensurePersonalLibrary(Long userId) {
        List<Project> existing = projectMapper.selectList(new LambdaQueryWrapper<Project>()
                .eq(Project::getUserId, userId)
                .eq(Project::getName, PERSONAL_LIBRARY_NAME)
                .eq(Project::getStatus, PROJECT_STATUS_ACTIVE)
                .eq(Project::getDeleted, 0L)
                .orderByAsc(Project::getId)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0).getId();
        }
        Project library = new Project();
        library.setUserId(userId);
        library.setName(PERSONAL_LIBRARY_NAME);
        library.setDescription("小组解散时自动转入的共享文献");
        library.setStatus(PROJECT_STATUS_ACTIVE);
        library.setCreatedBy(userId);
        library.setUpdatedBy(userId);
        projectMapper.insert(library);
        return library.getId();
    }

    /** 幂等关联项目文献：已存在未删除关联时跳过，返回是否新写入 */
    private boolean linkPaperToProject(Long projectId, Long paperId, Long userId) {
        Long exists = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (exists != null && exists > 0) {
            return false;
        }
        ProjectPaper link = new ProjectPaper();
        link.setProjectId(projectId);
        link.setPaperId(paperId);
        link.setAddedBy(userId);
        link.setReadingStatus(READING_STATUS_UNREAD);
        link.setIsFavorite(0);
        link.setCreatedBy(userId);
        link.setUpdatedBy(userId);
        projectPaperMapper.insert(link);
        return true;
    }

    private GroupAnnouncement requireAnnouncement(Long groupId, Long announcementId) {
        GroupAnnouncement row = announcementMapper.selectById(announcementId);
        if (row == null || (row.getDeleted() != null && row.getDeleted() != 0L)
                || !groupId.equals(row.getGroupId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "公告不存在或已删除");
        }
        return row;
    }

    private GroupExitRequest requireExitRequest(Long groupId, Long requestId) {
        GroupExitRequest row = exitRequestMapper.selectById(requestId);
        if (row == null || (row.getDeleted() != null && row.getDeleted() != 0L)
                || !groupId.equals(row.getGroupId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "退出申请不存在或已删除");
        }
        return row;
    }

    /** 批量补齐导师名称与当前用户身份，避免逐行查询 */
    private List<GroupResponse> toGroupResponses(List<ResearchGroup> groups, Long userId, String roleCode) {
        if (groups.isEmpty()) {
            return List.of();
        }
        List<Long> groupIds = groups.stream().map(ResearchGroup::getId).toList();
        List<GroupMember> members = memberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                .in(GroupMember::getGroupId, groupIds)
                .eq(GroupMember::getStatus, STATUS_ACTIVE)
                .eq(GroupMember::getDeleted, 0L));
        Map<Long, Long> counts = new HashMap<>();
        Map<Long, String> myRoles = new HashMap<>();
        for (GroupMember member : members) {
            counts.merge(member.getGroupId(), 1L, Long::sum);
            if (Objects.equals(member.getUserId(), userId)) {
                myRoles.put(member.getGroupId(), member.getMemberRole());
            }
        }
        Map<Long, String> mentorNames = userNames(groups.stream().map(ResearchGroup::getMentorId).toList());
        int reviewDeadlineDays = configService.applicationReviewDays();
        return groups.stream()
                .map(group -> toGroupResponse(group, mentorNames.get(group.getMentorId()),
                        counts.getOrDefault(group.getId(), 0L), myRoles.get(group.getId()), userId, roleCode,
                        reviewDeadlineDays))
                .toList();
    }

    private GroupResponse toResponse(ResearchGroup group, Long userId, String roleCode) {
        return toGroupResponses(List.of(group), userId, roleCode).get(0);
    }

    private GroupResponse toGroupResponse(ResearchGroup group, String mentorName, long memberCount,
                                          String membershipRole, Long userId, String roleCode,
                                          int reviewDeadlineDays) {
        String myRole = Objects.equals(group.getMentorId(), userId)
                ? "MENTOR" : (membershipRole == null ? "NONE" : membershipRole);
        boolean manageable = ROLE_ADMIN.equals(roleCode) || Objects.equals(group.getMentorId(), userId);
        return new GroupResponse(group.getId(), group.getName(), group.getMentorId(), mentorName,
                group.getDescription(), group.getResearchFields(), toKeywords(group.getKeywords()),
                group.getRecruitStatus(), group.getRecruitCount(), group.getRecruitRequirements(),
                group.getTeamFeatures(), group.getAchievements(), group.getMentorIntro(),
                group.getVisibility(), group.getMaxMembers(), group.getStatus(), memberCount,
                myRole, manageable, reviewDeadlineDays, group.getCreatedAt(), group.getUpdatedAt());
    }

    private GroupExitRequestResponse toExitRequestResponse(GroupExitRequest row) {
        Map<Long, String> names = userNames(List.of(row.getUserId()));
        ResearchGroup group = groupMapper.selectById(row.getGroupId());
        String groupName = group == null ? "小组已解散" : group.getName();
        return new GroupExitRequestResponse(row.getId(), row.getGroupId(), groupName, row.getUserId(),
                names.getOrDefault(row.getUserId(), "未知成员"), row.getReason(), row.getStatus(),
                row.getReviewedBy(), row.getReviewedAt(), row.getRejectReason(), row.getCreatedAt());
    }

    private GroupApplicationResponse toApplicationResponse(GroupApplication application) {
        String applicantName = userNames(List.of(application.getApplicantId()))
                .getOrDefault(application.getApplicantId(), "未知用户");
        return new GroupApplicationResponse(application.getId(), application.getGroupId(),
                application.getApplicantId(), applicantName, application.getName(), application.getMajor(),
                application.getGrade(), application.getIntro(), application.getResearchExperience(),
                application.getInterests(), application.getSkills(), application.getAttachmentUrl(),
                application.getStatus(), application.getRejectReason(), application.getReviewedBy(),
                application.getReviewedAt(), application.getDeadlineAt(), application.getCreatedAt());
    }

    private List<GroupPaperResponse> toPaperResponses(List<GroupPaper> links) {
        if (links.isEmpty()) {
            return List.of();
        }
        List<Long> paperIds = links.stream().map(GroupPaper::getPaperId).distinct().toList();
        Map<Long, String> titles = new HashMap<>();
        paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                        .in(Paper::getId, paperIds)
                        .eq(Paper::getDeleted, 0L))
                .forEach(paper -> titles.put(paper.getId(), paper.getTitle()));
        Map<Long, String> names = userNames(links.stream().map(GroupPaper::getSharedBy).toList());
        return links.stream()
                .map(link -> new GroupPaperResponse(link.getId(), link.getGroupId(), link.getPaperId(),
                        titles.getOrDefault(link.getPaperId(), "文献已删除"), link.getSharedBy(),
                        names.getOrDefault(link.getSharedBy(), "未知成员"), link.getNote(), link.getCreatedAt()))
                .toList();
    }

    private AnnouncementResponse toAnnouncementResponse(GroupAnnouncement row, Map<Long, String> names,
                                                        boolean readByMe, long readCount) {
        return new AnnouncementResponse(row.getId(), row.getGroupId(), row.getTitle(), row.getContent(),
                row.getPinned() != null && row.getPinned() == 1, row.getPublishedBy(),
                names.getOrDefault(row.getPublishedBy(), "未知用户"), row.getCreatedAt(), row.getUpdatedAt(),
                readByMe, readCount);
    }

    private Map<Long, String> userNames(Collection<Long> userIds) {
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .in(SysUser::getId, ids)
                        .eq(SysUser::getDeleted, 0L))
                .forEach(user -> names.put(user.getId(), user.getDisplayName()));
        return names;
    }

    private String normalizeVisibility(String visibility) {
        if (visibility == null || visibility.isBlank()) {
            return VISIBILITY_PUBLIC;
        }
        String upper = visibility.trim().toUpperCase();
        if (!VISIBILITY_VALUES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的小组可见性：" + visibility);
        }
        return upper;
    }

    private String normalizeRecruitStatus(String recruitStatus) {
        if (recruitStatus == null || recruitStatus.isBlank()) {
            return RECRUIT_OPEN;
        }
        String upper = recruitStatus.trim().toUpperCase();
        if (!RECRUIT_VALUES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的招募状态：" + recruitStatus);
        }
        return upper;
    }

    private List<String> toKeywords(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }
}
