package com.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.backend.entities.AppUser;
import com.backend.entities.ClearanceLevel;
import com.backend.entities.Role;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;

class JwtServiceTest {

    private static final String SECRET = "testSecretKeyThatIsAtLeast32BytesLongForHS256Security!";
    private static final long EXPIRATION_MS = 3600_000L;

    private JwtService jwtService;
    private AppUser user;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(SECRET, EXPIRATION_MS);
        user = new AppUser();
        user.setId(42L);
        user.setEmail("jan@example.com");
        user.setRole(Role.ADMIN);
        user.setClearanceLevel(ClearanceLevel.SPECIALIST);
    }

    @Test
    void generateAndParseToken_preservesClaims() {
        String token = jwtService.generateToken(user, Instant.now().plusSeconds(3600));
        Claims claims = jwtService.parseClaims(token);

        assertThat(claims.getSubject()).isEqualTo("jan@example.com");
        assertThat(claims.get("userId", Long.class)).isEqualTo(42L);
        assertThat(claims.get("role", String.class)).isEqualTo("ADMIN");
        assertThat(claims.get("clearanceLevel", String.class)).isEqualTo("SPECIALIST");
    }

    @Test
    void parseClaims_expiredToken_throwsExpiredJwtException() {
        String token = jwtService.generateToken(user, Instant.now().minusSeconds(60));

        assertThatThrownBy(() -> jwtService.parseClaims(token))
                .isInstanceOf(ExpiredJwtException.class);
    }
}
