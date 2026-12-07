package com.researchos.profile;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.collab.ResearchGroup;
import com.researchos.collab.mapper.ResearchGroupMapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.profile.dto.PublicProfileResponse;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import com.researchos.research.ResearchAchievement;
import com.researchos.research.mapper.ResearchAchievementMapper;
import com.researchos.search.dto.PublicAchievementItem;
import com.researchos.search.dto.PublicGroupItem;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;

/**
 * 公开个人主页用例：只暴露显式公开的成果（public_visible=1）与小组（PUBLIC + ACTIVE）。
 * 主页未公开时，仅本人与管理员可见完整信息，其他访问者只拿到展示名与公开标记。
 */
@Service
public class ProfileService {

    private static final int MAX_PROFILE_ITEMS = 20;
    private static final String ROLE_ADMIN = "ADMIN";
    private static final String VISIBILITY_PUBLIC = "PUBLIC";
    private static final String STATUS_ACTIVE = "ACTIVE";

    private final SysUserMapper userMapper;
    private final ProjectMapper projectMapper;
    private final ResearchAchievementMapper achievementMapper;
    private final ResearchGroupMapper groupMapper;

    public ProfileService(SysUserMapper userMapper, ProjectMapper projectMapper,
                          ResearchAchievementMapper achievementMapper, ResearchGroupMapper groupMapper) {
        this.userMapper = userMapper;
        this.projectMapper = projectMapper;
        this.achievementMapper = achievementMapper;
        this.groupMapper = groupMapper;
    }

    public PublicProfileResponse view(Long targetUserId, Long viewerId, String viewerRole) {
        SysUser user = requireUser(targetUserId);
        boolean mentorVerified = isTrue(user.getMentorVerified());
        boolean profilePublic = isTrue(user.getProfilePublic());
        boolean privileged = (viewerId != null && viewerId.equals(targetUserId))
                || ROLE_ADMIN.equals(viewerRole);

        if (!profilePublic && !privileged) {
            return new PublicProfileResponse(user.getId(), user.getDisplayName(), mentorVerified,
                    null, null, null, false, List.of(), List.of());
        }
        return new PublicProfileResponse(user.getId(), user.getDisplayName(), mentorVerified,
                user.getResearchField(), user.getResearchInterests(), user.getBio(), profilePublic,
                publicAchievements(targetUserId), publicGroups(user));
    }

    /** 本人项目下的公开成果，最多 20 条 */
    private List<PublicAchievementItem> publicAchievements(Long userId) {
        List<Long> projectIds = projectMapper.selectList(new LambdaQueryWrapper<Project>()
                        .eq(Project::getUserId, userId)
                        .eq(Project::getDeleted, 0L))
                .stream().map(Project::getId).toList();
        if (projectIds.isEmpty()) {
            return List.of();
        }
        return achievementMapper.selectList(new LambdaQueryWrapper<ResearchAchievement>()
                        .in(ResearchAchievement::getProjectId, projectIds)
                        .eq(ResearchAchievement::getPublicVisible, 1)
                        .eq(ResearchAchievement::getDeleted, 0L)
                        .orderByDesc(ResearchAchievement::getId)
                        .last("LIMIT " + MAX_PROFILE_ITEMS))
                .stream()
                .map(item -> new PublicAchievementItem(item.getId(), item.getTitle(),
                        item.getAchievementType(), item.getStatus(), item.getAchievedAt(),
                        item.getVenue(), item.getDescription()))
                .toList();
    }

    /** 该用户作为导师的公开且活跃小组，最多 20 条 */
    private List<PublicGroupItem> publicGroups(SysUser mentor) {
        return groupMapper.selectList(new LambdaQueryWrapper<ResearchGroup>()
                        .eq(ResearchGroup::getMentorId, mentor.getId())
                        .eq(ResearchGroup::getVisibility, VISIBILITY_PUBLIC)
                        .eq(ResearchGroup::getStatus, STATUS_ACTIVE)
                        .eq(ResearchGroup::getDeleted, 0L)
                        .orderByDesc(ResearchGroup::getId)
                        .last("LIMIT " + MAX_PROFILE_ITEMS))
                .stream()
                .map(group -> new PublicGroupItem(group.getId(), group.getName(), group.getDescription(),
                        group.getResearchFields(), toKeywords(group.getKeywords()), group.getRecruitStatus(),
                        group.getRecruitCount(), group.getMaxMembers(),
                        mentor.getDisplayName() == null ? "" : mentor.getDisplayName()))
                .toList();
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null || (user.getDeleted() != null && user.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "用户不存在或已注销");
        }
        return user;
    }

    private boolean isTrue(Integer flag) {
        return flag != null && flag == 1;
    }

    private List<String> toKeywords(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }
}
