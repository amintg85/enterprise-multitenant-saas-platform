package com.nimbus.saas.security;

import com.nimbus.saas.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/** Issues and verifies short-lived HS256 access tokens bound to a user and (optionally) an organization. */
@Service
public class JwtService {
    public static final String AUDIENCE = "nimbus-api";

    private final SecretKey key;
    private final AppProperties.Jwt config;
    private final Clock clock;

    public JwtService(AppProperties props, Clock clock) {
        this.config = props.jwt();
        this.key = Keys.hmacShaKeyFor(config.secret().getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
    }

    public record AccessToken(String value, Instant expiresAt) {}

    public record Claimset(UUID userId, UUID organizationId) {}

    public AccessToken issue(UUID userId, UUID organizationId) {
        Instant now = clock.instant();
        Instant expires = now.plus(config.accessTtl());
        var builder = Jwts.builder()
                .issuer(config.issuer())
                .audience().add(AUDIENCE).and()
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expires));
        if (organizationId != null) {
            builder.claim("org", organizationId.toString());
        }
        return new AccessToken(builder.signWith(key, Jwts.SIG.HS256).compact(), expires);
    }

    /** @throws JwtException if the token is malformed, forged, expired, or for another issuer/audience. */
    public Claimset verify(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(config.issuer())
                .requireAudience(AUDIENCE)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
        String org = claims.get("org", String.class);
        return new Claimset(UUID.fromString(claims.getSubject()), org == null ? null : UUID.fromString(org));
    }
}
