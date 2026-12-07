package com.researchos.profile;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.profile.dto.PublicProfileResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公开个人主页。只读接口，只返回档案与显式公开的成果/小组，不返回邮箱与角色内部码。
 */
@Tag(name = "个人主页")
@RestController
@RequestMapping("/api/v1/users")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @Operation(summary = "查看指定用户的公开个人主页")
    @WebLog
    @GetMapping("/{id}/profile")
    public Result<PublicProfileResponse> profile(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long id) {
        return Result.success(profileService.view(id, principal.userId(), principal.roleCode()));
    }
}
