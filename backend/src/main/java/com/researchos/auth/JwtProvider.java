package com.researchos.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 签发与解析（HS256）。
 * 只使用 jjwt-gson 序列化器，不引入 Jackson 2。
 */
@Component
public class JwtProvider {

    private final SecretKey key;
    private final AuthProperties properties;

    public JwtProvider(AuthProperties properties) {
        this.properties = properties;
        this.key = Keys.hmacShaKeyFor(properties.getJwtSecret().getBytes(StandardCharsets.UTF_8));
    }

    public IssuedToken issueAccessToken(Long userId, String roleCode) {
        String jti = UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(properties.getAccessTtlMinutes() * 60L);
        String token = Jwts.builder()
                .subject(String.valueOf(userId))
                .id(jti)
                .claim("role", roleCode)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key)
                .compact();
        return new IssuedToken(token, jti, expiresAt.getEpochSecond());
    }

    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    public long accessTtlSeconds() {
        return properties.getAccessTtlMinutes() * 60L;
    }

    public long refreshTtlSeconds() {
        return properties.getRefreshTtlDays() * 24 * 3600L;
    }

    /**
     * 已签发的访问令牌。
     */
    public record IssuedToken(String token, String jti, long expiresAtEpochSecond) {
    }
}
