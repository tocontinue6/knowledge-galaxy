package com.researchos.auth;

import com.researchos.common.util.JsonUtils;
import com.researchos.common.util.TraceIdHolder;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * JWT 认证过滤器：解析 Bearer 令牌、校验黑名单、写入 SecurityContext。
 * 解析失败不抛异常，交由 AuthenticationEntryPoint 统一返回 JSON 401。
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);
    private static final String BLACKLIST_PREFIX = "auth:blacklist:";

    private final JwtProvider jwtProvider;
    private final StringRedisTemplate redisTemplate;
    private final TokenRevocationService revocationService;

    public JwtAuthFilter(JwtProvider jwtProvider, StringRedisTemplate redisTemplate,
                         TokenRevocationService revocationService) {
        this.jwtProvider = jwtProvider;
        this.redisTemplate = redisTemplate;
        this.revocationService = revocationService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    jakarta.servlet.FilterChain chain) throws jakarta.servlet.ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            try {
                var claims = jwtProvider.parse(token);
                String jti = claims.getId();
                if (jti == null || !isBlacklisted(jti)) {
                    Long userId = Long.valueOf(claims.getSubject());
                    var issuedAt = claims.getIssuedAt();
                    if (revocationService.isRevoked(userId,
                            issuedAt == null ? null : issuedAt.toInstant())) {
                        // 账号被禁用/注销后，已签发的访问令牌立即失效
                        SecurityContextHolder.clearContext();
                    } else {
                        String role = claims.get("role", String.class);
                        AuthPrincipal principal = new AuthPrincipal(userId, role);
                        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                                principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
                        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(authentication);
                    }
                }
            } catch (Exception ex) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }

    private boolean isBlacklisted(String jti) {
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(BLACKLIST_PREFIX + jti));
        } catch (RuntimeException ex) {
            // Redis 不可用时降级为放行，避免整站不可用；登出失效能力依赖 Redis 可用
            log.warn("黑名单查询失败，按未拉黑处理 jti={} cause={}", jti, ex.getMessage());
            return false;
        }
    }
}
