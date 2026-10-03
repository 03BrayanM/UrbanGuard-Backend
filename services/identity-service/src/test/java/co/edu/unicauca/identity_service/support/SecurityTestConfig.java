package co.edu.unicauca.identity_service.support;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * JWT decoder de test con clave RSA fija y utilidad para firmar tokens con los
 * custom claims de UrbanGuard. Reemplaza el decoder del issuer-uri (que haría
 * red real) sin tocar la lógica de autorización.
 */
@TestConfiguration(proxyBeanMethods = false)
public class SecurityTestConfig {

    public static final String ISSUER = "https://urbanguard-test.auth0.com/";
    public static final String AUDIENCE = "https://urbanguard.com";
    public static final String ROL_CLAIM = "https://urbanguard.com/rol";
    public static final String STAFF_CLAIM = "https://urbanguard.com/staff";
    public static final String AUTH_TIME_CLAIM = "https://urbanguard.com/auth_time";

    private static final KeyPair KEY_PAIR = generateKeyPair();

    @Bean
    JwtDecoder jwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) KEY_PAIR.getPublic()).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER),
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(AUDIENCE))));
        return decoder;
    }

    /** Firma un JWT (RS256) con los claims dados. {@code rol=null} omite el claim. */
    public static String token(String subject, String rol, String scopes) {
        return token(subject, rol, scopes, null);
    }

    /** Firma un JWT con rol y/o staff booleano (plataforma). */
    public static String token(String subject, String rol, String scopes, Boolean staff) {
        return tokenWithIssuerAndAudience(subject, rol, scopes, staff, ISSUER, AUDIENCE);
    }

    public static String tokenWithAuthTime(String subject, Instant authTime) {
        return tokenWithAuthTime(subject, null, null, authTime);
    }

    public static String tokenWithAuthTime(String subject, String rol, String scopes, Instant authTime) {
        return tokenWithIssuerAndAudience(subject, rol, scopes, null, authTime, ISSUER, AUDIENCE);
    }

    public static String tokenWithIssuerAndAudience(
            String subject, String rol, String scopes, String issuer, String audience) {
        return tokenWithIssuerAndAudience(subject, rol, scopes, null, null, issuer, audience);
    }

    public static String tokenWithIssuerAndAudience(
            String subject, String rol, String scopes, Boolean staff, String issuer, String audience) {
        return tokenWithIssuerAndAudience(subject, rol, scopes, staff, null, issuer, audience);
    }

    public static String tokenWithIssuerAndAudience(
            String subject, String rol, String scopes, Boolean staff, Instant authTime, String issuer, String audience) {
        RSAKey rsaKey = new RSAKey.Builder((RSAPublicKey) KEY_PAIR.getPublic())
                .privateKey((RSAPrivateKey) KEY_PAIR.getPrivate())
                .keyID("test-key")
                .build();
        JWKSource<SecurityContext> jwks = new ImmutableJWKSet<>(new JWKSet(rsaKey));
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(jwks);

        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(List.of(audience))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600));
        if (subject != null) {
            claims.subject(subject);
        }
        if (rol != null) {
            claims.claim(ROL_CLAIM, rol);
        }
        if (staff != null) {
            claims.claim(STAFF_CLAIM, staff);
        }
        if (authTime != null) {
            claims.claim(AUTH_TIME_CLAIM, authTime.getEpochSecond());
        }
        if (scopes != null && !scopes.isBlank()) {
            claims.claim("scope", scopes);
        }
        return encoder.encode(JwtEncoderParameters.from(claims.build())).getTokenValue();
    }

    /** Clave pública servida por una prueba de la autoconfiguración JWT real. */
    public static String publicJwksJson() {
        RSAKey publicKey = new RSAKey.Builder((RSAPublicKey) KEY_PAIR.getPublic())
                .keyID("test-key")
                .build();
        return new JWKSet(publicKey).toString();
    }

    /** Token firmado con otra clave → debe rechazarse por firma inválida. */
    public static String tokenFirmaInvalida() {
        KeyPair other = generateKeyPair();
        RSAKey rsaKey = new RSAKey.Builder((RSAPublicKey) other.getPublic())
                .privateKey((RSAPrivateKey) other.getPrivate())
                .keyID("other-key")
                .build();
        JWKSource<SecurityContext> jwks = new ImmutableJWKSet<>(new JWKSet(rsaKey));
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(jwks);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject("intruso")
                .audience(List.of("https://urbanguard.com"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        return encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo generar la clave de test", e);
        }
    }
}
