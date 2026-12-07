package com.researchos.config;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端平台参数接口。仅 ADMIN 可访问，写操作在 ConfigService 内写审计。
 */
@Tag(name = "平台参数配置")
@RestController
@RequestMapping("/api/v1/admin/config")
public class AdminConfigController {

    private final ConfigService configService;

    public AdminConfigController(ConfigService configService) {
        this.configService = configService;
    }

    @Operation(summary = "平台参数总览（ADMIN）")
    @WebLog
    @GetMapping
    public Result<Map<String, String>> get(@AuthenticationPrincipal AuthPrincipal principal) {
        requireAdmin(principal);
        return Result.success(configService.all());
    }

    @Operation(summary = "更新平台参数（ADMIN，键值对象）")
    @WebLog
    @PutMapping
    public Result<Map<String, String>> update(@AuthenticationPrincipal AuthPrincipal principal,
                                              @RequestBody Map<String, Object> values) {
        requireAdmin(principal);
        configService.update(principal.userId(), values);
        return Result.success(configService.all());
    }

    private void requireAdmin(AuthPrincipal principal) {
        if (!"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可维护平台参数");
        }
    }
}
