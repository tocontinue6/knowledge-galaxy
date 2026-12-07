package com.researchos.user;

import com.researchos.auth.AuthPrincipal;
import com.researchos.auth.AuthService;
import com.researchos.auth.dto.UserProfileResponse;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户接口。走认证态，用于前端刷新页面后恢复会话。
 */
@Tag(name = "用户")
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final AuthService authService;

    public UserController(AuthService authService) {
        this.authService = authService;
    }

    @Operation(summary = "获取当前登录用户")
    @WebLog
    @GetMapping("/me")
    public Result<UserProfileResponse> me(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(authService.me(principal.userId()));
    }
}
