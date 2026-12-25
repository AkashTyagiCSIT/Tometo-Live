package com.tomatolive.auth;

import com.tomatolive.user.UserRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

@Service
public class JwtService {

    private final SecretKey signingKey;
    private final long expiryMinutes;

    public JwtService(@Value("${tomato.jwt.secret}") String secret,
                      @Value("${tomato.jwt.expiry-minutes:1440}") long expiryMinutes) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must be at least 32 bytes long");
        }
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expiryMinutes = expiryMinutes;
    }

    public String generateToken(UserPrincipal principal) {
        Instant now = Instant.now();
        Instant exp = now.plus(expiryMinutes, ChronoUnit.MINUTES);

        var builder = Jwts.builder()
                .subject(principal.email())
                .claim("uid", principal.userId())
                .claim("role", principal.role().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp));

        if (principal.actorId() != null) {
            builder.claim("actorId", principal.actorId());
        }

        return builder.signWith(signingKey).compact();
    }

    public UserPrincipal parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String email = claims.getSubject();
        Long userId = claims.get("uid", Number.class).longValue();
        UserRole role = UserRole.valueOf(claims.get("role", String.class));
        Number actorNum = claims.get("actorId", Number.class);
        Long actorId = actorNum != null ? actorNum.longValue() : null;
        return new UserPrincipal(userId, email, role, actorId);
    }
}
