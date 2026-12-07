package com.researchos.auth;

import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 未认证入口：过滤器链内的异常不会走 @RestControllerAdvice，
 * 必须在这里返回与业务一致的 JSON 结构，避免前端收到 HTML。
 */
@Component
public class RestAuthEntryPoint implements AuthenticationEntryPoint {

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String body = JsonUtils.toJson(Result.failure(ResultCode.AUTH_REQUIRED));
        response.getWriter().write(body);
    }
}
