package co.edu.unicauca.identity_service.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Traduccion de claims a authorities del {@link SecurityConfig}. Cubre los claims
 * ausentes, en blanco y combinados con {@code scope}, que el slice HTTP no
 * ejercita de forma explicita.
 */
class SecurityConfigTest {

    private static final String ROL_CLAIM = "https://urbanguard.com/rol";
    private static final String STAFF_CLAIM = "https://urbanguard.com/staff";

    private final SecurityConfig securityConfig = new SecurityConfig();
    private final ClaimsProperties claimsProperties = new ClaimsProperties(ROL_CLAIM, STAFF_CLAIM, "https://urbanguard.com/auth_time");

    @Test
    void shouldMapScopeAndRolClaims() {
        AbstractAuthenticationToken token = convert(Map.of("scope", "write:users", ROL_CLAIM, "ADMIN"));

        assertThat(authorities(token)).contains("ROLE_ADMIN", "SCOPE_write:users");
    }

    @Test
    void shouldOmitRolAuthorityWhenClaimIsMissing() {
        AbstractAuthenticationToken token = convert(Map.of("scope", "read:users"));

        assertThat(authorities(token)).contains("SCOPE_read:users")
                .noneMatch(authority -> authority.startsWith("ROLE_"));
    }

    @Test
    void shouldOmitRolAuthorityWhenClaimIsBlank() {
        AbstractAuthenticationToken token = convert(Map.of(ROL_CLAIM, "   ", STAFF_CLAIM, Boolean.FALSE));

        assertThat(authorities(token)).noneMatch(authority -> authority.startsWith("ROLE_"));
    }

    @Test
    void shouldAddSuperadminAuthorityWhenStaffClaimIsTrue() {
        AbstractAuthenticationToken token = convert(Map.of(ROL_CLAIM, "GUARD", STAFF_CLAIM, Boolean.TRUE));

        assertThat(authorities(token)).contains("ROLE_GUARD", "ROLE_SUPERADMIN");
    }

    private AbstractAuthenticationToken convert(Map<String, Object> claims) {
        Converter<Jwt, ? extends AbstractAuthenticationToken> converter =
                securityConfig.jwtAuthenticationConverter(claimsProperties);
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "RS256").subject("auth0|abc123");
        claims.forEach(builder::claim);
        return converter.convert(builder.build());
    }

    private static List<String> authorities(AbstractAuthenticationToken token) {
        return token.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList();
    }
}
