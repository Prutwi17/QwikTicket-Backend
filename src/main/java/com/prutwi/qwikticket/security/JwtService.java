package com.prutwi.qwikticket.security;

import com.prutwi.qwikticket.common.AppException;
import com.prutwi.qwikticket.config.AppProperties;
import com.prutwi.qwikticket.domain.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

/** Issues and verifies the signed access/refresh tokens. */
@Service
public class JwtService {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final AppProperties props;
    private final SecretKey key;

    public JwtService(AppProperties props) {
        this.props = props;
        this.key = Keys.hmacShaKeyFor(props.jwt().secret().getBytes(StandardCharsets.UTF_8));
    }

    public String issueAccessToken(User user) {
        return issue(user, TYPE_ACCESS, props.jwt().accessTokenTtlMinutes(), ChronoUnit.MINUTES);
    }

    public String issueRefreshToken(User user) {
        return issue(user, TYPE_REFRESH, props.jwt().refreshTokenTtlDays(), ChronoUnit.DAYS);
    }

    private String issue(User user, String type, long amount, ChronoUnit unit) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .id(java.util.UUID.randomUUID().toString())
                .claim("email", user.getEmail())
                .claim("name", user.getFullName())
                .claim("role", user.getRole().name())
                .claim("type", type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(amount, unit)))
                .signWith(key)
                .compact();
    }

    /**
     * @return the parsed claims
     * @throws AppException 401 when the token is malformed, expired or has the wrong type
     */
    public Claims parse(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token)
                    .getPayload();
            if (!TYPE_ACCESS.equals(claims.get("type", String.class))) {
                throw new AppException(401, "Expected an access token.");
            }
            return claims;
        } catch (JwtException | IllegalArgumentException ex) {
            throw new AppException(401, "Invalid or expired session token.");
        }
    }

    /** Looser parse used by the refresh endpoint, which accepts refresh tokens. */
    public Claims parseAny(String token) {
        try {
            return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        } catch (JwtException | IllegalArgumentException ex) {
            throw new AppException(401, "Invalid or expired session token.");
        }
    }

    public long accessTtlSeconds() {
        return props.jwt().accessTokenTtlMinutes() * 60;
    }

    public long refreshTtlSeconds() {
        return props.jwt().refreshTokenTtlDays() * 24 * 60 * 60;
    }
}
