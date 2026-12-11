package com.researchos.profile;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.profile.dto.PublicProfileResponse;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

/**
 * 公开个人主页用例：主页未公开时，仅本人与管理员可见完整档案，其他访问者只拿到展示名与公开标记。
 */
@Service
public class ProfileService {

    private static final String ROLE_ADMIN = "ADMIN";

    private final SysUserMapper userMapper;

    public ProfileService(SysUserMapper userMapper) {
        this.userMapper = userMapper;
    }

    public PublicProfileResponse view(Long targetUserId, Long viewerId, String viewerRole) {
        SysUser user = requireUser(targetUserId);
        boolean mentorVerified = isTrue(user.getMentorVerified());
        boolean profilePublic = isTrue(user.getProfilePublic());
        boolean privileged = (viewerId != null && viewerId.equals(targetUserId))
                || ROLE_ADMIN.equals(viewerRole);

        if (!profilePublic && !privileged) {
            return new PublicProfileResponse(user.getId(), user.getDisplayName(), mentorVerified,
                    null, null, null, false);
        }
        return new PublicProfileResponse(user.getId(), user.getDisplayName(), mentorVerified,
                user.getResearchField(), user.getResearchInterests(), user.getBio(), profilePublic);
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
}
