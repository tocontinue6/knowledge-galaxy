package com.researchos.auth.dto;

import java.util.List;

/**
 * 登录方式概览：第三方身份列表 + 是否已设置邮箱与密码（用于解绑保护提示）。
 */
public record LoginIdentitiesResponse(
        List<LoginIdentityResponse> identities,
        boolean hasPassword,
        boolean hasEmail
) {
}
