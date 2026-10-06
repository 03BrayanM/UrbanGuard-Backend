package co.edu.unicauca.api_gateway;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.config.GlobalCorsProperties;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;

import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@ActiveProfiles("test")
class ApiGatewayApplicationTests {

    private static final String ISSUER = "https://issuer.urbanguard.test/";
    private static final String AUDIENCE = "https://urbanguard.test/api";
    private static final String JOIN_CODES_PATH = "/api/complexes/8f08b636-b69b-40f9-8252-340049437e15/join-codes";
    private static final String GUARDS_PATH = "/api/complexes/8f08b636-b69b-40f9-8252-340049437e15/guards";
    private static final RSAKey SIGNING_KEY = generateKey();
    private static final RSAKey OTHER_KEY = generateKey();
    private static final AtomicInteger communityCalls = new AtomicInteger();
    private static final AtomicInteger identityCalls = new AtomicInteger();
    private static final AtomicReference<ForwardedRequest> lastCommunityForwarded = new AtomicReference<>();
    private static final AtomicReference<ForwardedRequest> lastIdentityForwarded = new AtomicReference<>();
    private static final AtomicBoolean failCommunity = new AtomicBoolean();
    private static final HttpServer communityDownstream = startCommunityDownstream();
    private static final HttpServer identityDownstream = startIdentityDownstream();

    @Autowired
    private WebTestClient webTestClient;

    @LocalServerPort
    private int port;

    @Autowired
    private GlobalCorsProperties gatewayCors;

    @MockBean
    private RedisRateLimiter redisRateLimiter;

    @BeforeEach
    void allowExistingRateLimiterWithoutRedis() {
        when(redisRateLimiter.isAllowed(anyString(), anyString()))
                .thenReturn(Mono.just(new RateLimiter.Response(true, Map.of())));
    }

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("JWT_ISSUER_URI", () -> ISSUER);
        registry.add("JWT_AUDIENCE", () -> AUDIENCE);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + communityDownstream.getAddress().getPort() + "/jwks");
        registry.add("COMMUNITY_SERVICE_URI",
                () -> "http://127.0.0.1:" + communityDownstream.getAddress().getPort());
        registry.add("IDENTITY_SERVICE_URI",
                () -> "http://127.0.0.1:" + identityDownstream.getAddress().getPort());
    }

    @AfterAll
    static void stopDownstreams() {
        communityDownstream.stop(0);
        identityDownstream.stop(0);
    }

    @Test
    void approvedPostRoutesPreserveMethodPathAndOriginalBearer() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        for (String path : new String[] {
                "/api/activations/verification-requests",
                "/api/activations/verifications",
                "/api/complexes"
        }) {
            int before = communityCalls.get();
            int identityBefore = identityCalls.get();
            webTestClient.post().uri(path).header("Authorization", bearer)
                    .bodyValue("{}").exchange().expectStatus().isNoContent()
                    .expectHeader().doesNotExist("Set-Cookie");
            assertThat(communityCalls.get()).isEqualTo(before + 1);
            assertThat(identityCalls.get()).isEqualTo(identityBefore);
            assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("POST", path, bearer));
        }
    }

    @Test
    void joinCodePostPreservesExactPathAndOriginalBearer() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        int communityBefore = communityCalls.get();
        int identityBefore = identityCalls.get();
        webTestClient.post().uri(JOIN_CODES_PATH).header("Authorization", bearer)
                .exchange().expectStatus().isNoContent();
        assertThat(communityCalls.get()).isEqualTo(communityBefore + 1);
        assertThat(identityCalls.get()).isEqualTo(identityBefore);
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("POST", JOIN_CODES_PATH, bearer));
    }

    @Test
    void guardsPostPreservesExactPathAndOriginalBearer() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        int communityBefore = communityCalls.get();
        int identityBefore = identityCalls.get();
        webTestClient.post().uri(GUARDS_PATH).header("Authorization", bearer)
                .bodyValue("{}").exchange().expectStatus().isNoContent();
        assertThat(communityCalls.get()).isEqualTo(communityBefore + 1);
        assertThat(identityCalls.get()).isEqualTo(identityBefore);
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("POST", GUARDS_PATH, bearer));
    }

    @Test
    void guardsPostWithoutBearerIsRejectedBeforeRouting() {
        int communityBefore = communityCalls.get();
        webTestClient.post().uri(GUARDS_PATH).bodyValue("{}")
                .exchange().expectStatus().isUnauthorized();
        assertThat(communityCalls.get()).isEqualTo(communityBefore);
    }

    @Test
    void passwordChangePostRoutesToIdentityServicePreservingBearer() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        int communityBefore = communityCalls.get();
        int identityBefore = identityCalls.get();

        webTestClient.post()
                .uri("/api/users/me/password-change")
                .header("Authorization", bearer)
                .exchange()
                .expectStatus().isEqualTo(202);

        assertThat(identityCalls.get()).isEqualTo(identityBefore + 1);
        assertThat(communityCalls.get()).isEqualTo(communityBefore);
        assertThat(lastIdentityForwarded.get()).isEqualTo(
                new ForwardedRequest("POST", "/api/users/me/password-change", bearer));
    }

    @Test
    void complexListingGetPreservesExactPathBearerAndDownstreamResponse() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        int communityBefore = communityCalls.get();
        int identityBefore = identityCalls.get();
        webTestClient.get().uri("/api/complexes").header("Authorization", bearer)
                .exchange().expectStatus().isOk()
                .expectHeader().contentType("application/json")
                .expectBody().json("[]");
        assertThat(communityCalls.get()).isEqualTo(communityBefore + 1);
        assertThat(identityCalls.get()).isEqualTo(identityBefore);
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("GET", "/api/complexes", bearer));
    }

    @Test
    void existingUsersRouteStillForwardsToIdentityService() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        int before = identityCalls.get();
        int communityBefore = communityCalls.get();
        webTestClient.get().uri("/api/users/me").header("Authorization", bearer)
                .exchange().expectStatus().isAccepted();
        assertThat(identityCalls.get()).isEqualTo(before + 1);
        assertThat(communityCalls.get()).isEqualTo(communityBefore);
        assertThat(lastIdentityForwarded.get()).isEqualTo(new ForwardedRequest("GET", "/api/users/me", bearer));
    }

    @Test
    void missingAndInvalidBearerAreRejectedBeforeRouting() {
        int before = communityCalls.get();
        WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build()
                .get().uri("/api/complexes")
                .header("Origin", "http://localhost:3000")
                .exchange().expectStatus().isUnauthorized();
        webTestClient.get().uri("/api/complexes").header("Authorization", "Bearer malformed")
                .exchange().expectStatus().isUnauthorized();
        webTestClient.get().uri("/api/complexes")
                .header("Authorization", "Bearer " + token(ISSUER, AUDIENCE, OTHER_KEY,
                        Instant.now().plusSeconds(300)))
                .exchange().expectStatus().isUnauthorized();
        assertThat(communityCalls.get()).isEqualTo(before);
    }

    @Test
    void wrongIssuerAudienceAndExpiredBearerAreRejected() {
        int before = communityCalls.get();
        for (String rejectedToken : new String[] {
                token("https://other-issuer.test/", AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300)),
                token(ISSUER, "https://other-api.test/", SIGNING_KEY, Instant.now().plusSeconds(300)),
                token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().minusSeconds(300))
        }) {
            webTestClient.get().uri("/api/complexes")
                    .header("Authorization", "Bearer " + rejectedToken)
                    .exchange().expectStatus().isUnauthorized();
        }
        assertThat(communityCalls.get()).isEqualTo(before);
    }

    @Test
    void onlyTechnicalHealthIsPublicAndDoesNotRevealDetails() {
        webTestClient.get().uri("/actuator/health").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.components").doesNotExist();
        for (String path : new String[] {
                "/actuator/gateway/routes", "/actuator/metrics", "/actuator/prometheus",
                "/actuator/info", "/fallback/community", "/api/auth/login"
        }) {
            webTestClient.get().uri(path).exchange().expectStatus().isUnauthorized();
        }
    }

    @Test
    void configuredCorsOriginCanPreflightComplexListingGetWithoutBearer() {
        assertThat(gatewayCors.getCorsConfigurations()).containsKey("/**");
        assertThat(gatewayCors.getCorsConfigurations().get("/**").getAllowedOrigins())
                .contains("http://localhost:3000");
        assertThat(gatewayCors.getCorsConfigurations().get("/**").getAllowedMethods()).contains("GET");
        assertThat(gatewayCors.getCorsConfigurations().get("/**").getAllowedHeaders())
                .contains("Authorization", "Content-Type");
        WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build()
                .options().uri("/api/complexes")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:3000");
        webTestClient.get().uri("/api/complexes").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void unapprovedCorsOriginCannotPreflight() {
        WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build()
                .options().uri("/api/complexes")
                .header("Origin", "https://unapproved.example")
                .header("Access-Control-Request-Method", "GET")
                .exchange().expectStatus().isForbidden()
                .expectHeader().doesNotExist("Access-Control-Allow-Origin");
    }

    @Test
    void communityFailureUsesComplexListingGetFallback() {
        String token = token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        failCommunity.set(true);
        try {
            webTestClient.get().uri("/api/complexes")
                    .headers(headers -> headers.setBearerAuth(token))
                    .exchange().expectStatus().isEqualTo(503);
        } finally {
            failCommunity.set(false);
        }
    }

    @Test
    void retiredAndUnknownRoutesAreNotForwardedWithValidBearer() {
        int before = communityCalls.get();
        String token = token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        for (String path : new String[] {
                "/api/community/posts", "/api/auth/login", "/api/unknown-endpoint",
                "/api/activations/other"
        }) {
            webTestClient.post().uri(path).headers(headers -> headers.setBearerAuth(token))
                    .exchange().expectStatus().isNotFound();
        }
        webTestClient.put().uri("/api/complexes").headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isNotFound();
        webTestClient.delete().uri("/api/complexes").headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isNotFound();
        webTestClient.get().uri("/api/complexes/8f08b636-b69b-40f9-8252-340049437e15")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isNotFound();
        webTestClient.get().uri(JOIN_CODES_PATH).headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isNotFound();
        webTestClient.post().uri("/api/complexes/8f08b636-b69b-40f9-8252-340049437e15/join-codes/extra")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isNotFound();
        assertThat(communityCalls.get()).isEqualTo(before);
    }

    @Test
    void correlationIdIsReturnedForAuthenticatedUnknownRoute() {
        webTestClient.get().uri("/api/unknown-route")
                .headers(headers -> headers.setBearerAuth(
                        token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300))))
                .header("X-Correlation-ID", "test-correlation-123")
                .exchange().expectStatus().isNotFound()
                .expectHeader().valueEquals("X-Correlation-ID", "test-correlation-123");
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("gateway-test-key").generate();
        } catch (Exception exception) {
            throw new IllegalStateException("Could not generate test signing key", exception);
        }
    }

    private static String token(String issuer, String audience, RSAKey key, Instant expiresAt) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(issuer).audience(audience).subject("auth0|gateway-test-user")
                    .issueTime(new Date()).expirationTime(Date.from(expiresAt)).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(SIGNING_KEY.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (Exception exception) {
            throw new IllegalStateException("Could not sign test token", exception);
        }
    }

    private static HttpServer startCommunityDownstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/jwks", exchange -> {
                byte[] body = new JWKSet(SIGNING_KEY.toPublicJWK()).toString()
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(body);
                }
            });
            server.createContext("/", exchange -> {
                exchange.getRequestBody().readAllBytes();
                communityCalls.incrementAndGet();
                if (failCommunity.get()) {
                    exchange.close();
                    return;
                }
                lastCommunityForwarded.set(new ForwardedRequest(exchange.getRequestMethod(),
                        exchange.getRequestURI().getRawPath(),
                        exchange.getRequestHeaders().getFirst("Authorization")));
                if ("GET".equals(exchange.getRequestMethod())
                        && "/api/complexes".equals(exchange.getRequestURI().getRawPath())) {
                    byte[] body = "[]".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    try (var output = exchange.getResponseBody()) {
                        output.write(body);
                    }
                    return;
                }
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start local test downstream", exception);
        }
    }

    private static HttpServer startIdentityDownstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                exchange.getRequestBody().readAllBytes();
                lastIdentityForwarded.set(new ForwardedRequest(exchange.getRequestMethod(),
                        exchange.getRequestURI().getRawPath(),
                        exchange.getRequestHeaders().getFirst("Authorization")));
                identityCalls.incrementAndGet();
                exchange.sendResponseHeaders(202, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start local identity downstream", exception);
        }
    }

    private record ForwardedRequest(String method, String path, String authorization) {
    }
}
