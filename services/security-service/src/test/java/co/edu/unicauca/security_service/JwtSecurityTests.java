package co.edu.unicauca.security_service;

import co.edu.unicauca.security_service.service.CheckpointStore;
import co.edu.unicauca.security_service.service.PatrolRouteStore;
import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import javax.sql.DataSource;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {
    "spring.autoconfigure.exclude="
        + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
        + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
        + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
    "management.health.rabbit.enabled=false"
})
@AutoConfigureMockMvc
class JwtSecurityTests {
    @MockitoBean DataSource dataSource;
    @MockitoBean CheckpointStore checkpointStore;
    @MockitoBean PatrolRouteStore patrolRouteStore;
    @MockitoBean co.edu.unicauca.security_service.repository.PatrolRouteRepository patrolRouteRepository;
    @MockitoBean co.edu.unicauca.security_service.repository.PatrolRouteScheduleRepository patrolRouteScheduleRepository;
    @MockitoBean co.edu.unicauca.security_service.service.PatrolOccurrenceStore patrolOccurrenceStore;
    @MockitoBean co.edu.unicauca.security_service.service.PatrolExecutionStore patrolExecutionStore;
    @MockitoBean co.edu.unicauca.security_service.service.PatrolComplianceService patrolComplianceService;
    @MockitoBean co.edu.unicauca.security_service.repository.PatrolJdbcRepository patrolJdbcRepository;
    @MockitoBean co.edu.unicauca.security_service.repository.PatrolComplianceRepository patrolComplianceRepository;
    @MockitoBean co.edu.unicauca.security_service.repository.PatrolComplianceNotificationRepository complianceNotificationRepository;
    @MockitoBean co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository patrolEventOutboxRepository;
    @MockitoBean co.edu.unicauca.security_service.repository.PatrolGuardSnapshotRepository patrolGuardSnapshotRepository;
    @MockitoBean org.springframework.jdbc.core.JdbcTemplate patrolTimeoutJdbcTemplate;
    @MockitoBean co.edu.unicauca.security_service.repository.PatrolReportRepository patrolReportRepository;
    @MockitoBean co.edu.unicauca.security_service.repository.PackageDeliveryRepository packageDeliveryRepository;
    @MockitoBean org.springframework.transaction.PlatformTransactionManager patrolReportTransactionManager;
    @MockitoBean CommunityAuthorizationClient communityAuthorizationClient;
    private static final String ISSUER = "https://issuer.test/";
    private static final String AUDIENCE = "urbanguard-test";
    private static final KeyPair KEY = keyPair();
    private static final HttpServer JWKS = jwksServer();

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("AUTH0_ISSUER_URI", () -> ISSUER);
        registry.add("AUTH0_AUDIENCE", () -> AUDIENCE);
        registry.add("RABBITMQ_USERNAME", () -> "test-user");
        registry.add("RABBITMQ_PASSWORD", () -> "test-password");
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
            () -> "http://127.0.0.1:" + JWKS.getAddress().getPort() + "/jwks.json");
    }

    @AfterAll
    static void stopServer() {
        JWKS.stop(0);
    }

    @Test
    void requiresJwtAndDoesNotExposeOtherActuatorEndpoints() throws Exception {
        mvc.perform(get("/private")).andExpect(status().isUnauthorized());
        mvc.perform(get("/private").header("Authorization", "Bearer invalid"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
    }

    @Test
    void acceptsValidJwtAndDisablesCsrfForStatelessRequests() throws Exception {
        String jwt = token(KEY, ISSUER, AUDIENCE, Instant.now().plusSeconds(300));
        mvc.perform(get("/private").header("Authorization", "Bearer " + jwt))
            .andExpect(status().isNotFound());
        mvc.perform(post("/private").header("Authorization", "Bearer " + jwt))
            .andExpect(status().isNotFound());
    }

    @Test
    void rejectsIncorrectIssuer() throws Exception {
        assertRejected(token(KEY, "https://other.test/", AUDIENCE, Instant.now().plusSeconds(300)));
    }

    @Test
    void rejectsIncorrectAudience() throws Exception {
        assertRejected(token(KEY, ISSUER, "other-audience", Instant.now().plusSeconds(300)));
    }

    @Test
    void rejectsExpiredJwt() throws Exception {
        assertRejected(token(KEY, ISSUER, AUDIENCE, Instant.now().minusSeconds(120)));
    }

    @Test
    void rejectsWrongSignature() throws Exception {
        assertRejected(token(keyPair(), ISSUER, AUDIENCE, Instant.now().plusSeconds(300)));
    }

    private void assertRejected(String jwt) throws Exception {
        mvc.perform(get("/private").header("Authorization", "Bearer " + jwt))
            .andExpect(status().isUnauthorized());
    }

    private static String token(KeyPair key, String issuer, String audience, Instant expiry) {
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(
            new JWKSet(rsaKey(key))));
        Instant issued = expiry.isBefore(Instant.now())
            ? expiry.minusSeconds(300) : Instant.now().minusSeconds(1);
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(issuer).subject("auth0|test").audience(List.of(audience))
            .issuedAt(issued).expiresAt(expiry).build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test-key").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private static HttpServer jwksServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] body = new JWKSet(rsaKey(KEY).toPublicJWK())
                .toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/jwks.json", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(body);
                }
            });
            server.start();
            return server;
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static RSAKey rsaKey(KeyPair key) {
        return new RSAKey.Builder((RSAPublicKey) key.getPublic())
            .privateKey((RSAPrivateKey) key.getPrivate()).keyID("test-key").build();
    }

    private static KeyPair keyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
