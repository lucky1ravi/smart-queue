package com.smartqueue.security;
import com.smartqueue.model.*;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Service
public class JwtService {
    private final SecretKey key;
    private final long expiryMs;

    public JwtService(@Value("${app.jwt.secret}") String secret, @Value("${app.jwt.expiry-hours:12}") long hours) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expiryMs = hours * 3_600_000L;
    }

    public String issue(AppUser u) {
        Date now = new Date();
        JwtBuilder b = Jwts.builder().subject(String.valueOf(u.getId()))
                .claim("email", u.getEmail()).claim("role", u.getRole().name())
                .issuedAt(now).expiration(new Date(now.getTime() + expiryMs));
        if (u.getOrganization() != null) b.claim("org", u.getOrganization().getId());
        return b.signWith(key).compact();
    }

    /** Returns null when the token is missing, malformed or expired. */
    public AuthUser parse(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            Number org = c.get("org", Number.class);
            return new AuthUser(Long.valueOf(c.getSubject()), c.get("email", String.class),
                    Role.valueOf(c.get("role", String.class)), org == null ? null : org.longValue());
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }
}
