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
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.config.GlobalCorsProperties;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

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
    private static final String COMPLEX_ID = "8f08b636-b69b-40f9-8252-340049437e15";
    private static final String INVITATION_ID = "e2718ec7-73aa-48cd-90d8-70b5d8e58c09";
    private static final String JOIN_CODES_PATH = "/api/complexes/" + COMPLEX_ID + "/join-codes";
    private static final String GUARDS_PATH = "/api/complexes/" + COMPLEX_ID + "/guards";
    private static final String UNIT_RENAME_PATH = "/api/complexes/" + COMPLEX_ID + "/units/" + INVITATION_ID;
    private static final String PQRS_PATH = "/api/complexes/" + COMPLEX_ID + "/pqrs";
    private static final String VISITOR_INVITATIONS_PATH =
            "/api/complexes/" + COMPLEX_ID + "/visitor-invitations";
    private static final String VISITOR_INVITATION_PATH =
            VISITOR_INVITATIONS_PATH + "/" + INVITATION_ID;
    private static final String VISITOR_INVITATION_CODE_PATH = VISITOR_INVITATION_PATH + "/code";
    private static final String VISITOR_VALIDATION_PATH = VISITOR_INVITATIONS_PATH + "/validation";
    private static final String VISITOR_HISTORY_PATH = VISITOR_INVITATIONS_PATH + "/history";
    private static final RSAKey SIGNING_KEY = generateKey();
    private static final RSAKey OTHER_KEY = generateKey();
    private static final AtomicInteger communityCalls = new AtomicInteger();
    private static final AtomicInteger identityCalls = new AtomicInteger();
    private static final AtomicInteger notificationCalls = new AtomicInteger();
    private static final AtomicInteger securityCalls = new AtomicInteger();
    private static final AtomicReference<ForwardedRequest> lastSecurityForwarded = new AtomicReference<>();
    private static final AtomicReference<String> lastSecurityBody = new AtomicReference<>();
    private static final AtomicReference<String> lastSecurityQuery = new AtomicReference<>();
    private static final AtomicReference<String> lastSecurityInternalKey = new AtomicReference<>();
    private static final AtomicReference<String> lastSecurityIdempotencyKey = new AtomicReference<>();
    private static final AtomicInteger securityStatus = new AtomicInteger(200);
    private static final AtomicBoolean failSecurity = new AtomicBoolean();
    private static final AtomicReference<ForwardedRequest> lastCommunityForwarded = new AtomicReference<>();
    private static final AtomicReference<String> lastCommunityQuery = new AtomicReference<>();
    private static final AtomicReference<ForwardedRequest> lastIdentityForwarded = new AtomicReference<>();
    private static final AtomicReference<String> lastIdentityBody = new AtomicReference<>();
    private static final AtomicReference<String> lastIdentityContentType = new AtomicReference<>();
    private static final AtomicReference<String> lastIdentityInternalKey = new AtomicReference<>();
    private static final AtomicInteger identityStatus = new AtomicInteger(202);
    private static final AtomicReference<ForwardedRequest> lastNotificationForwarded = new AtomicReference<>();
    private static final AtomicReference<String> lastNotificationInternalKey = new AtomicReference<>();
    private static final AtomicReference<String> lastCommunityBody = new AtomicReference<>();
    private static final AtomicReference<Map<String, String>> lastCommunityHeaders = new AtomicReference<>();
    private static final AtomicReference<DownstreamResponse> communityResponse = new AtomicReference<>();
    private static final AtomicBoolean failCommunity = new AtomicBoolean();
    private static final HttpServer communityDownstream = startCommunityDownstream();
    private static final HttpServer identityDownstream = startIdentityDownstream();
    private static final HttpServer notificationDownstream = startNotificationDownstream();
    private static final HttpServer securityDownstream = startSecurityDownstream();

    @Autowired
    private WebTestClient webTestClient;

    @LocalServerPort
    private int port;

    @Autowired
    private GlobalCorsProperties gatewayCors;

    @Autowired
    private RouteLocator routeLocator;

    @Autowired
    private GatewayProperties gatewayProperties;

    @MockBean
    private RedisRateLimiter redisRateLimiter;

    @BeforeEach
    void allowExistingRateLimiterWithoutRedis() {
        failCommunity.set(false);
        failSecurity.set(false);
        securityStatus.set(200);
        identityStatus.set(202);
        communityResponse.set(null);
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
        registry.add("NOTIFICATION_SERVICE_URI",
                () -> "http://127.0.0.1:" + notificationDownstream.getAddress().getPort());
        registry.add("SECURITY_SERVICE_URI",
                () -> "http://127.0.0.1:" + securityDownstream.getAddress().getPort());
    }

    @AfterAll
    static void stopDownstreams() {
        communityDownstream.stop(0);
        identityDownstream.stop(0);
        notificationDownstream.stop(0);
        securityDownstream.stop(0);
    }

    @Test
    void patrolRouteOperationsForwardBearerPathBodyAndRemoveClientKeyWithoutPostRetry() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String collection = "/api/complexes/" + COMPLEX_ID + "/patrol-routes";
        String detail = collection + "/" + INVITATION_ID;
        String body = "{\"name\":\"North\",\"checkpointIds\":[\"" + INVITATION_ID + "\"]}";
        for (String route : new String[] {"POST " + collection, "GET " + collection, "GET " + detail}) {
            String method = route.substring(0, route.indexOf(' '));
            String path = route.substring(method.length() + 1);
            int before = securityCalls.get();
            var request = webTestClient.method(org.springframework.http.HttpMethod.valueOf(method))
                    .uri(path).header("Authorization", bearer).header("X-Internal-Key", "untrusted-client-key");
            if (method.equals("POST")) request.bodyValue(body).exchange().expectStatus().isOk();
            else request.exchange().expectStatus().isOk();
            assertThat(securityCalls.get()).isEqualTo(before + 1);
            assertThat(lastSecurityForwarded.get()).isEqualTo(new ForwardedRequest(method, path, bearer));
            assertThat(lastSecurityBody.get()).isEqualTo(method.equals("POST") ? body : "");
            assertThat(lastSecurityInternalKey.get()).isNull();
        }
        for (int status : new int[] {201, 400, 401, 403, 404, 409, 500}) {
            securityStatus.set(status);
            int before = securityCalls.get();
            webTestClient.post().uri(collection).header("Authorization", bearer).bodyValue(body)
                    .exchange().expectStatus().isEqualTo(status).expectBody().json("{\"ok\":true}");
            assertThat(securityCalls.get()).isEqualTo(before + 1);
        }
        // PUT, PATCH and DELETE on the detail resource are now routed to security-service;
        // they must forward the bearer and strip X-Internal-Key (same contract as GET/POST).
        securityStatus.set(200);
        for (String route : new String[] {"PUT " + detail, "PATCH " + detail, "DELETE " + detail}) {
            String method = route.substring(0, route.indexOf(' '));
            String path = route.substring(method.length() + 1);
            int before = securityCalls.get();
            var request = webTestClient.method(org.springframework.http.HttpMethod.valueOf(method))
                    .uri(path).header("Authorization", bearer).header("X-Internal-Key", "untrusted-client-key");
            if (!method.equals("DELETE")) request.bodyValue("{}").exchange().expectStatus().isOk();
            else request.exchange().expectStatus().isOk();
            assertThat(securityCalls.get()).isEqualTo(before + 1);
            assertThat(lastSecurityForwarded.get()).isEqualTo(new ForwardedRequest(method, path, bearer));
            assertThat(lastSecurityInternalKey.get()).isNull();
        }
        // Unauthenticated requests are rejected by the gateway before reaching the downstream
        int before = securityCalls.get();
        webTestClient.get().uri(collection).exchange().expectStatus().isUnauthorized();
        webTestClient.get().uri(collection).header("Authorization", "Bearer malformed")
                .exchange().expectStatus().isUnauthorized();
        assertThat(securityCalls.get()).isEqualTo(before);
        failSecurity.set(true);
        webTestClient.post().uri(collection).header("Authorization", bearer).bodyValue(body)
                .exchange().expectStatus().is5xxServerError();
        assertThat(securityCalls.get()).isEqualTo(before + 1);
    }

    @Test
    void patrolOccurrenceAndExecutionRoutesForwardOnlyDeclaredOperations() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String base = "/api/complexes/" + COMPLEX_ID;
        Map<String, String> routes = Map.of(
                "POST " + base + "/patrol-occurrences/batches", "{\"weekStartDate\":\"2026-10-19\"}",
                "GET " + base + "/patrol-occurrences?from=2026-10-19&to=2026-10-25", "",
                "GET " + base + "/patrol-occurrences/available?from=2026-10-19", "",
                "POST " + base + "/patrol-occurrences/" + INVITATION_ID + "/start", "",
                "GET " + base + "/patrol-executions/active", "",
                "GET " + base + "/patrol-executions/" + INVITATION_ID, "",
                "POST " + base + "/patrol-executions/" + INVITATION_ID + "/scans", "{\"uid\":\"01020304\"}");
        for (var route : routes.entrySet()) {
            String method = route.getKey().substring(0, route.getKey().indexOf(' '));
            String path = route.getKey().substring(method.length() + 1);
            int before = securityCalls.get();
            var request = webTestClient.method(org.springframework.http.HttpMethod.valueOf(method))
                    .uri(path).header("Authorization", bearer).header("X-Internal-Key", "untrusted")
                    .header("Idempotency-Key", "scan-key");
            if (route.getValue().isEmpty()) request.exchange().expectStatus().isOk();
            else request.bodyValue(route.getValue()).exchange().expectStatus().isOk();
            assertThat(securityCalls.get()).isEqualTo(before + 1);
            assertThat(lastSecurityForwarded.get()).isEqualTo(new ForwardedRequest(method,
                    path.split("\\?")[0], bearer));
            assertThat(lastSecurityQuery.get()).isEqualTo(path.contains("?") ? path.substring(path.indexOf('?') + 1) : null);
            assertThat(lastSecurityBody.get()).isEqualTo(route.getValue());
            assertThat(lastSecurityInternalKey.get()).isNull();
            assertThat(lastSecurityIdempotencyKey.get()).isEqualTo("scan-key");
        }

        for (String path : new String[] {base + "/patrol-occurrences/batches",
                base + "/patrol-occurrences/" + INVITATION_ID + "/start",
                base + "/patrol-executions/" + INVITATION_ID + "/scans"}) {
            int before = securityCalls.get();
            securityStatus.set(503);
            webTestClient.post().uri(path).header("Authorization", bearer).bodyValue("{}")
                    .exchange().expectStatus().isEqualTo(503);
            assertThat(securityCalls.get()).isEqualTo(before + 1);
        }
        int before = securityCalls.get();
        webTestClient.get().uri(base + "/patrol-executions/active").exchange().expectStatus().isUnauthorized();
        webTestClient.put().uri(base + "/patrol-occurrences").header("Authorization", bearer)
                .exchange().expectStatus().isNotFound();
        assertThat(securityCalls.get()).isEqualTo(before);
        assertThat(gatewayCors.getCorsConfigurations().get("/**").getAllowedHeaders()).contains("Idempotency-Key");
    }

    @Test
    void passwordResetRouteIsPublicPostOnlyAndForwardsToIdentityService() {
        int before = identityCalls.get();
        String path = "/api/auth/password-reset";
        String body = "{\"email\":\"user@example.com\"}";

        webTestClient.post().uri(path).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue(body).exchange().expectStatus().isAccepted();

        assertThat(identityCalls.get()).isEqualTo(before + 1);
        assertThat(lastIdentityForwarded.get()).isEqualTo(new ForwardedRequest("POST", path, null));
        assertThat(lastIdentityBody.get()).isEqualTo(body);
        assertThat(lastIdentityInternalKey.get()).isNull();
        webTestClient.get().uri(path).exchange().expectStatus().isUnauthorized();
        webTestClient.post().uri(path + "/").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void passwordResetRouteReturnsTooManyRequestsWhenIpBucketIsEmpty() {
        when(redisRateLimiter.isAllowed(anyString(), anyString()))
                .thenReturn(Mono.just(new RateLimiter.Response(false, Map.of())));
        int before = identityCalls.get();

        webTestClient.post().uri("/api/auth/password-reset")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue("{\"email\":\"user@example.com\"}")
                .exchange().expectStatus().isEqualTo(429);

        assertThat(identityCalls.get()).isEqualTo(before);
    }

    @Test
    void patrolComplianceGetRoutesPreserveBearerQueryAndStatusWithoutClientInternalKey() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String collection = "/api/complexes/" + COMPLEX_ID + "/patrol-compliance";
        String query = "from=2026-10-19&to=2026-10-25&routeId=" + INVITATION_ID + "&compliance=PENDING";
        String detail = collection + "/" + INVITATION_ID;
        for (String path : new String[] {collection + "?" + query, detail}) {
            int before = securityCalls.get();
            webTestClient.get().uri(path).header("Authorization", bearer)
                    .header("X-Internal-Key", "untrusted-client-key")
                    .exchange().expectStatus().isOk();
            assertThat(securityCalls.get()).isEqualTo(before + 1);
            assertThat(lastSecurityForwarded.get()).isEqualTo(new ForwardedRequest("GET",
                    path.split("\\?")[0], bearer));
            assertThat(lastSecurityQuery.get()).isEqualTo(path.contains("?") ? query : null);
            assertThat(lastSecurityInternalKey.get()).isNull();
        }
        for (int downstream : new int[] {400, 401, 403, 404, 500, 503}) {
            securityStatus.set(downstream);
            int before = securityCalls.get();
            webTestClient.get().uri(detail).header("Authorization", bearer)
                    .exchange().expectStatus().isEqualTo(downstream);
            assertThat(securityCalls.get()).isEqualTo(before + 1);
        }
        int before = securityCalls.get();
        webTestClient.get().uri(collection).exchange().expectStatus().isUnauthorized();
        webTestClient.get().uri(collection).header("Authorization", "Bearer malformed")
                .exchange().expectStatus().isUnauthorized();
        webTestClient.post().uri(collection).header("Authorization", bearer).bodyValue("{}")
                .exchange().expectStatus().isNotFound();
        webTestClient.put().uri(detail).header("Authorization", bearer)
                .exchange().expectStatus().isNotFound();
        assertThat(securityCalls.get()).isEqualTo(before);
    }

    @Test
    void patrolReportRoutesRequireJwtAndPreserveBearerWhileRemovingClientKey() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String collection = "/api/complexes/" + COMPLEX_ID + "/patrol-reports";
        String detail = collection + "/" + INVITATION_ID;
        String[] paths = {collection, collection + "/mine?from=2026-10-23&to=2026-10-23",
                collection + "?from=2026-10-23&to=2026-10-23", detail,
                detail + "/image-access"};
        for (int i = 0; i < paths.length; i++) {
            String method = i == 0 ? "POST" : "GET";
            int before = securityCalls.get();
            var request = webTestClient.method(org.springframework.http.HttpMethod.valueOf(method))
                    .uri(paths[i]).header("Authorization", bearer)
                    .header("X-Internal-Key", "untrusted-client-key");
            if (i == 0) request.header("Idempotency-Key", "report-1").bodyValue("image-payload")
                    .exchange().expectStatus().isOk();
            else request.exchange().expectStatus().isOk();
            assertThat(securityCalls.get()).isEqualTo(before + 1);
            assertThat(lastSecurityForwarded.get()).isEqualTo(new ForwardedRequest(method,
                    paths[i].split("\\?")[0], bearer));
            assertThat(lastSecurityInternalKey.get()).isNull();
            if (i == 0) assertThat(lastSecurityIdempotencyKey.get()).isEqualTo("report-1");
        }
        int before = securityCalls.get();
        webTestClient.post().uri(collection).bodyValue("image-payload").exchange().expectStatus().isUnauthorized();
        webTestClient.put().uri(collection).header("Authorization", bearer)
                .exchange().expectStatus().isNotFound();
        assertThat(securityCalls.get()).isEqualTo(before);
        failSecurity.set(true);
        webTestClient.post().uri(collection).header("Authorization", bearer)
                .bodyValue("image-payload").exchange().expectStatus().is5xxServerError();
        assertThat(securityCalls.get()).isEqualTo(before + 1);
    }

    @Test
    void checkpointRoutesPreserveMethodPathQueryBodyBearerAndStatusesWithoutPostRetry() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String collection = "/api/complexes/" + COMPLEX_ID + "/checkpoints";
        String detail = collection + "/" + INVITATION_ID;
        Map<String, String> routes = Map.of(
                "POST " + collection, "{\"name\":\"Gate\",\"uid\":\"01020304\"}",
                "GET " + collection + "?active=false", "",
                "GET " + detail, "",
                "PATCH " + detail, "{\"active\":false}",
                "POST " + detail + "/tag-assignments", "{\"uid\":\"01020304\"}");
        for (var route : routes.entrySet()) {
            String method = route.getKey().substring(0, route.getKey().indexOf(' '));
            String path = route.getKey().substring(method.length() + 1);
            int before = securityCalls.get();
            var request = webTestClient.method(org.springframework.http.HttpMethod.valueOf(method))
                    .uri(path).header("Authorization", bearer).header("X-Internal-Key", "untrusted-client-key");
            if (!route.getValue().isEmpty())
                request.bodyValue(route.getValue()).exchange().expectStatus().isOk().expectBody().json("{\"ok\":true}");
            else
                request.exchange().expectStatus().isOk().expectBody().json("{\"ok\":true}");
            assertThat(securityCalls.get()).isEqualTo(before + 1);
            assertThat(lastSecurityForwarded.get()).isEqualTo(new ForwardedRequest(method,
                    path.split("\\?")[0], bearer));
            assertThat(lastSecurityBody.get()).isEqualTo(route.getValue());
            assertThat(lastSecurityQuery.get()).isEqualTo(path.contains("?") ? path.substring(path.indexOf('?') + 1) : null);
            assertThat(lastSecurityInternalKey.get()).isNull();
        }
        for (int status : new int[] {201, 400, 403, 404, 409, 500}) {
            securityStatus.set(status);
            int before = securityCalls.get();
            webTestClient.post().uri(collection).header("Authorization", bearer).bodyValue("{}")
                    .exchange().expectStatus().isEqualTo(status).expectBody().json("{\"ok\":true}");
            assertThat(securityCalls.get()).isEqualTo(before + 1);
        }
        int before = securityCalls.get();
        webTestClient.post().uri(collection).bodyValue("{}").exchange().expectStatus().isUnauthorized();
        assertThat(securityCalls.get()).isEqualTo(before);
        webTestClient.get().uri(detail + "/tag-assignments").header("Authorization", bearer)
                .exchange().expectStatus().isNotFound();
        assertThat(securityCalls.get()).isEqualTo(before);
        failSecurity.set(true);
        webTestClient.post().uri(detail + "/tag-assignments").header("Authorization", bearer)
                .bodyValue("{}").exchange().expectStatus().is5xxServerError();
        assertThat(securityCalls.get()).isEqualTo(before + 1);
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
    void unitRenamePatchPreservesExactPathBodyAndOriginalBearer() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String body = "{\"identifier\":\"A-101\"}";
        int communityBefore = communityCalls.get();
        int identityBefore = identityCalls.get();
        webTestClient.patch().uri(UNIT_RENAME_PATH).header("Authorization", bearer)
                .header("Content-Type", "application/json")
                .bodyValue(body).exchange().expectStatus().isNoContent();
        assertThat(communityCalls.get()).isEqualTo(communityBefore + 1);
        assertThat(identityCalls.get()).isEqualTo(identityBefore);
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("PATCH", UNIT_RENAME_PATH, bearer));
        assertThat(lastCommunityBody.get()).isEqualTo(body);
    }

    @Test
    void notificationDeviceTokenPostAndDeletePreserveMethodPathAndOriginalBearer() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        int communityBefore = communityCalls.get();
        int identityBefore = identityCalls.get();
        int before = notificationCalls.get();
        webTestClient.post().uri("/api/notifications/device-token").header("Authorization", bearer)
                .bodyValue("{}").exchange().expectStatus().isNoContent()
                .expectHeader().doesNotExist("Set-Cookie");
        webTestClient.delete().uri("/api/notifications/device-token").header("Authorization", bearer)
                .exchange().expectStatus().isNoContent();
        assertThat(notificationCalls.get()).isEqualTo(before + 2);
        assertThat(communityCalls.get()).isEqualTo(communityBefore);
        assertThat(identityCalls.get()).isEqualTo(identityBefore);
        assertThat(lastNotificationForwarded.get()).isEqualTo(
                new ForwardedRequest("DELETE", "/api/notifications/device-token", bearer));
    }

    @Test
    void notificationDeviceTokenWithoutBearerIsRejectedBeforeRouting() {
        int before = notificationCalls.get();
        webTestClient.post().uri("/api/notifications/device-token").bodyValue("{}")
                .exchange().expectStatus().isUnauthorized();
        webTestClient.delete().uri("/api/notifications/device-token")
                .exchange().expectStatus().isUnauthorized();
        assertThat(notificationCalls.get()).isEqualTo(before);
    }

    @Test
    void notificationUndeclaredRoutesAreNotForwardedWithValidBearer() {
        int before = notificationCalls.get();
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        webTestClient.post().uri("/api/notifications/other")
                .header("Authorization", bearer).exchange().expectStatus().isNotFound();
        webTestClient.put().uri("/api/notifications/device-token")
                .header("Authorization", bearer).bodyValue("{}").exchange().expectStatus().isNotFound();
        webTestClient.get().uri("/api/notifications/device-token")
                .header("Authorization", bearer).exchange().expectStatus().isNotFound();
        assertThat(notificationCalls.get()).isEqualTo(before);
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
    void reactivatePostRoutesToIdentityServicePreservingBearer() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        int communityBefore = communityCalls.get();
        int identityBefore = identityCalls.get();

        webTestClient.post()
                .uri("/api/users/auth0-target/reactivate")
                .header("Authorization", bearer)
                .exchange()
                .expectStatus().isEqualTo(202);

        assertThat(identityCalls.get()).isEqualTo(identityBefore + 1);
        assertThat(communityCalls.get()).isEqualTo(communityBefore);
        assertThat(lastIdentityForwarded.get()).isEqualTo(
                new ForwardedRequest("POST", "/api/users/auth0-target/reactivate", bearer));
    }

    @Test
    void ownProfileGetAndMultipartPutRouteOnlyWithJwtAndStripClientKey() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String profile = "/api/users/me/profile";
        String photo = "/api/users/me/profile-photo";
        int before = identityCalls.get();
        webTestClient.get().uri(profile).header("Authorization", bearer)
                .header("X-Internal-Key", "forged").exchange().expectStatus().isEqualTo(202);
        assertThat(identityCalls.get()).isEqualTo(before + 1);
        assertThat(lastIdentityForwarded.get()).isEqualTo(new ForwardedRequest("GET", profile, bearer));
        assertThat(lastIdentityInternalKey.get()).isNull();

        String body = "--test-boundary\r\nContent-Disposition: form-data; name=\"image\"; filename=\"x.png\"\r\n"
                + "Content-Type: image/png\r\n\r\nimage-bytes\r\n--test-boundary--\r\n";
        webTestClient.put().uri(photo).header("Authorization", bearer)
                .header("X-Internal-Key", "forged")
                .header("Content-Type", "multipart/form-data; boundary=test-boundary")
                .bodyValue(body).exchange().expectStatus().isEqualTo(202);
        assertThat(identityCalls.get()).isEqualTo(before + 2);
        assertThat(lastIdentityForwarded.get()).isEqualTo(new ForwardedRequest("PUT", photo, bearer));
        assertThat(lastIdentityInternalKey.get()).isNull();
        assertThat(lastIdentityContentType.get()).startsWith("multipart/form-data;");
        assertThat(lastIdentityBody.get()).isEqualTo(body);

        webTestClient.get().uri(profile).exchange().expectStatus().isUnauthorized();
        webTestClient.put().uri(photo).bodyValue(body).exchange().expectStatus().isUnauthorized();
        assertThat(identityCalls.get()).isEqualTo(before + 2);

        identityStatus.set(502);
        webTestClient.put().uri(photo).header("Authorization", bearer)
                .header("Content-Type", "multipart/form-data; boundary=test-boundary")
                .bodyValue(body).exchange().expectStatus().isEqualTo(502);
        assertThat(identityCalls.get()).isEqualTo(before + 3);
    }

    @Test
    void pqrsPostRoutesOnlyWithJwtAndPreservesKeyWithoutInternalKeyOrRetry() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String requestBody = "{\"type\":\"PETITION\",\"subject\":\"Luz\",\"description\":\"Revisar\"}";
        communityResponse.set(new DownstreamResponse(201, "{\"status\":\"SUBMITTED\"}",
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));
        int before = communityCalls.get();
        webTestClient.post().uri(PQRS_PATH).header("Authorization", bearer)
                .header("Idempotency-Key", "pqrs-key-1")
                .header("X-Internal-Key", "forged")
                .header("Content-Type", "application/json").bodyValue(requestBody)
                .exchange().expectStatus().isCreated()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().jsonPath("$.status").isEqualTo("SUBMITTED");
        assertThat(communityCalls.get()).isEqualTo(before + 1);
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("POST", PQRS_PATH, bearer));
        assertThat(lastCommunityBody.get()).isEqualTo(requestBody);
        assertThat(lastCommunityHeaders.get()).containsEntry("Idempotency-Key", "pqrs-key-1")
                .doesNotContainKey("X-Internal-Key");

        webTestClient.post().uri(PQRS_PATH).bodyValue(requestBody)
                .exchange().expectStatus().isUnauthorized();
        assertThat(communityCalls.get()).isEqualTo(before + 1);

        failCommunity.set(true);
        webTestClient.post().uri(PQRS_PATH).header("Authorization", bearer)
                .header("Idempotency-Key", "pqrs-key-1").bodyValue(requestBody)
                .exchange().expectStatus().isEqualTo(503);
        assertThat(communityCalls.get()).isEqualTo(before + 2);
    }

    @Test
    void pqrsMineAndDetailGetRouteWithBearerAndWithoutClientInternalKey() {
        var mineRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-pqrs-mine")).blockFirst();
        var detailRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-pqrs-detail")).blockFirst();
        assertThat(mineRoute).isNotNull();
        assertThat(detailRoute).isNotNull();
        assertThat(mineRoute.getOrder()).isLessThan(detailRoute.getOrder());
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        communityResponse.set(new DownstreamResponse(200, "[]",
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));
        String mine = PQRS_PATH + "/mine";
        String detail = PQRS_PATH + "/" + INVITATION_ID;
        for (String path : new String[] {mine, detail}) {
            int before = communityCalls.get();
            webTestClient.get().uri(path).header("Authorization", bearer)
                    .header("X-Internal-Key", "forged")
                    .exchange().expectStatus().isOk()
                    .expectHeader().valueEquals("Cache-Control", "no-store");
            assertThat(communityCalls.get()).isEqualTo(before + 1);
            assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("GET", path, bearer));
            assertThat(lastCommunityHeaders.get()).doesNotContainKey("X-Internal-Key");
            webTestClient.get().uri(path).exchange().expectStatus().isUnauthorized();
            assertThat(communityCalls.get()).isEqualTo(before + 1);
        }
    }

    @Test
    void pqrsAdminListDetailAndStatusRoutesForwardWithBearerAndWithoutInternalKey() {
        var listRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-pqrs-admin-list")).blockFirst();
        var adminDetailRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-pqrs-admin-detail")).blockFirst();
        var statusRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-pqrs-status-update")).blockFirst();
        var detailRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-pqrs-detail")).blockFirst();
        assertThat(listRoute).isNotNull();
        assertThat(adminDetailRoute).isNotNull();
        assertThat(statusRoute).isNotNull();
        assertThat(detailRoute).isNotNull();
        // Las rutas administrativas son más específicas que /pqrs/{pqrsId} y deben ganar.
        assertThat(adminDetailRoute.getOrder()).isLessThan(detailRoute.getOrder());
        assertThat(statusRoute.getOrder()).isLessThan(detailRoute.getOrder());

        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        communityResponse.set(new DownstreamResponse(200, "[]",
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));

        int before = communityCalls.get();
        webTestClient.get().uri(PQRS_PATH).header("Authorization", bearer)
                .header("X-Internal-Key", "forged")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store");
        assertThat(communityCalls.get()).isEqualTo(before + 1);
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("GET", PQRS_PATH, bearer));
        assertThat(lastCommunityHeaders.get()).doesNotContainKey("X-Internal-Key");

        String adminDetail = PQRS_PATH + "/" + INVITATION_ID + "/admin";
        webTestClient.get().uri(adminDetail).header("Authorization", bearer)
                .header("X-Internal-Key", "forged")
                .exchange().expectStatus().isOk();
        assertThat(communityCalls.get()).isEqualTo(before + 2);
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("GET", adminDetail, bearer));
        assertThat(lastCommunityHeaders.get()).doesNotContainKey("X-Internal-Key");

        String statusPath = PQRS_PATH + "/" + INVITATION_ID + "/status";
        String body = "{\"status\":\"IN_PROGRESS\",\"response\":\"En revisión\"}";
        webTestClient.patch().uri(statusPath).header("Authorization", bearer)
                .header("X-Internal-Key", "forged")
                .header("Content-Type", "application/json").bodyValue(body)
                .exchange().expectStatus().isOk();
        assertThat(communityCalls.get()).isEqualTo(before + 3);
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("PATCH", statusPath, bearer));
        assertThat(lastCommunityBody.get()).isEqualTo(body);
        assertThat(lastCommunityHeaders.get()).doesNotContainKey("X-Internal-Key");

        // Sin JWT ninguna de las rutas administrativas se expone.
        int guarded = communityCalls.get();
        webTestClient.get().uri(PQRS_PATH).exchange().expectStatus().isUnauthorized();
        webTestClient.get().uri(adminDetail).exchange().expectStatus().isUnauthorized();
        webTestClient.patch().uri(statusPath).header("Content-Type", "application/json")
                .bodyValue(body).exchange().expectStatus().isUnauthorized();
        assertThat(communityCalls.get()).isEqualTo(guarded);

        // Un fallo del downstream no reintenta el cambio de estado.
        failCommunity.set(true);
        webTestClient.patch().uri(statusPath).header("Authorization", bearer)
                .header("Content-Type", "application/json").bodyValue(body)
                .exchange().expectStatus().isEqualTo(503);
        assertThat(communityCalls.get()).isEqualTo(guarded + 1);
    }

    @Test
    void announcementRoutesForwardListCreateImageAccessAndAttachmentWithBearer() {
        var postRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-announcements-post")).blockFirst();
        var listRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-announcements-collection")).blockFirst();
        var imageAccessRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-announcement-image-access")).blockFirst();
        var attachmentRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-announcement-attachment")).blockFirst();
        assertThat(postRoute).isNotNull();
        assertThat(listRoute).isNotNull();
        assertThat(imageAccessRoute).isNotNull();
        assertThat(attachmentRoute).isNotNull();

        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String listPath = "/api/complexes/" + COMPLEX_ID + "/announcements";
        String imageAccessPath = listPath + "/" + INVITATION_ID + "/image-access";
        String attachmentPath = listPath + "/" + INVITATION_ID + "/attachment";

        communityResponse.set(new DownstreamResponse(200, "[]",
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));
        int before = communityCalls.get();
        webTestClient.get().uri(listPath).header("Authorization", bearer)
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store");
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("GET", listPath, bearer));

        communityResponse.set(new DownstreamResponse(200,
                "{\"url\":\"https://cdn.example/image.jpg\",\"expiresAt\":\"2026-10-31T12:00:00Z\"}",
                Map.of("Content-Type", "application/json")));
        webTestClient.get().uri(imageAccessPath).header("Authorization", bearer)
                .exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.url").isEqualTo("https://cdn.example/image.jpg");
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("GET", imageAccessPath, bearer));

        communityResponse.set(new DownstreamResponse(200, "pdf",
                Map.of("Content-Type", "application/pdf")));
        webTestClient.get().uri(attachmentPath).header("Authorization", bearer)
                .exchange().expectStatus().isOk()
                .expectHeader().contentType("application/pdf");
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("GET", attachmentPath, bearer));

        communityResponse.set(new DownstreamResponse(201, "{}",
                Map.of("Content-Type", "application/json")));
        webTestClient.post().uri(listPath).header("Authorization", bearer)
                .header("Content-Type", "application/json").bodyValue("{}")
                .exchange().expectStatus().isCreated();
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("POST", listPath, bearer));

        assertThat(communityCalls.get()).isEqualTo(before + 4);

        int guarded = communityCalls.get();
        webTestClient.get().uri(imageAccessPath).exchange().expectStatus().isUnauthorized();
        assertThat(communityCalls.get()).isEqualTo(guarded);
    }

    @Test
    void announcementDetailRoutesForwardUpdateAndDeleteWithBearer() {
        var updateRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-announcements-update")).blockFirst();
        var deleteRoute = routeLocator.getRoutes()
                .filter(route -> route.getId().equals("community-service-announcements-delete")).blockFirst();
        assertThat(updateRoute).isNotNull();
        assertThat(deleteRoute).isNotNull();

        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String detailPath = "/api/complexes/" + COMPLEX_ID + "/announcements/" + INVITATION_ID;

        communityResponse.set(new DownstreamResponse(200, "{}",
                Map.of("Content-Type", "application/json")));
        int before = communityCalls.get();
        webTestClient.put().uri(detailPath).header("Authorization", bearer)
                .header("Content-Type", "application/json").bodyValue("{}")
                .exchange().expectStatus().isOk();
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("PUT", detailPath, bearer));

        communityResponse.set(new DownstreamResponse(204, "", Map.of()));
        webTestClient.delete().uri(detailPath).header("Authorization", bearer)
                .exchange().expectStatus().isNoContent();
        assertThat(lastCommunityForwarded.get()).isEqualTo(new ForwardedRequest("DELETE", detailPath, bearer));
        assertThat(communityCalls.get()).isEqualTo(before + 2);

        int guarded = communityCalls.get();
        webTestClient.delete().uri(detailPath).exchange().expectStatus().isUnauthorized();
        assertThat(communityCalls.get()).isEqualTo(guarded);
    }

    @Test
    void visitorInvitationPostPreservesBearerBodyPathCreatedAndNoStore() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String requestBody = "{\"visitorName\":\"Ana\",\"guestCount\":2,\"visitDate\":\"2026-10-02\"}";
        String responseBody = "{\"invitationId\":\"" + INVITATION_ID
                + "\",\"code\":\"visitor-code\",\"visitDate\":\"2026-10-02\"}";
        communityResponse.set(new DownstreamResponse(201, responseBody,
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));

        int before = communityCalls.get();
        webTestClient.post().uri(VISITOR_INVITATIONS_PATH)
                .header("Authorization", bearer)
                .header("Content-Type", "application/json")
                .bodyValue(requestBody)
                .exchange().expectStatus().isCreated()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().json(responseBody);

        assertThat(communityCalls.get()).isEqualTo(before + 1);
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("POST", VISITOR_INVITATIONS_PATH, bearer));
        assertThat(lastCommunityBody.get()).isEqualTo(requestBody);
        assertThat(lastCommunityHeaders.get())
                .containsEntry("Content-Type", "application/json")
                .containsEntry("X-Gateway-Source", "UrbanGuard-Gateway")
                .doesNotContainKeys("X-User-Id", "X-User-Roles");
    }

    @Test
    void visitorValidationPostPreservesRequestAndSuccessResponse() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String requestBody = "{\"code\":\"visitor-secret\"}";
        String responseBody = "{\"invitationId\":\"" + INVITATION_ID
                + "\",\"visitorName\":\"Ana\",\"guestCount\":3,\"visitDate\":\"2026-10-06\","
                + "\"status\":\"USED\",\"usedAt\":\"2026-10-06T12:00:00Z\"}";
        communityResponse.set(new DownstreamResponse(200, responseBody,
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));

        int before = communityCalls.get();
        webTestClient.post().uri(VISITOR_VALIDATION_PATH)
                .header("Authorization", bearer)
                .header("Content-Type", "application/json")
                .bodyValue(requestBody)
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().json(responseBody);

        assertThat(communityCalls.get()).isEqualTo(before + 1);
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("POST", VISITOR_VALIDATION_PATH, bearer));
        assertThat(lastCommunityBody.get()).isEqualTo(requestBody);
        assertThat(lastCommunityHeaders.get())
                .containsEntry("Content-Type", "application/json")
                .doesNotContainKeys("X-User-Id", "X-User-Roles");
    }

    @Test
    void visitorValidationErrorsPassThroughWithoutRetry() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        for (Map.Entry<Integer, String> caseValue : Map.of(
                400, "BAD_REQUEST", 401, "UNAUTHORIZED", 403, "FORBIDDEN", 404, "INVALID_TOKEN",
                410, "EXPIRED", 500, "SERVER_ERROR").entrySet()) {
            assertValidationErrorPassesThrough(bearer, caseValue.getKey(), caseValue.getValue());
        }
        assertValidationErrorPassesThrough(bearer, 409, "USED");
        assertValidationErrorPassesThrough(bearer, 409, "NOT_YET_VALID");
    }

    private void assertValidationErrorPassesThrough(String bearer, int status, String reason) {
        String responseBody = "{\"reason\":\"" + reason + "\",\"message\":\"rejected\"}";
        communityResponse.set(new DownstreamResponse(status, responseBody,
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));
        int before = communityCalls.get();
        webTestClient.post().uri(VISITOR_VALIDATION_PATH)
                .header("Authorization", bearer)
                .header("Content-Type", "application/json")
                .bodyValue("{\"code\":\"visitor-secret\"}")
                .exchange().expectStatus().isEqualTo(status)
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().json(responseBody);
        assertThat(communityCalls.get()).isEqualTo(before + 1);
    }

    @Test
    void visitorValidationConnectionFailureDoesNotRetry() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        failCommunity.set(true);
        int before = communityCalls.get();
        webTestClient.post().uri(VISITOR_VALIDATION_PATH)
                .header("Authorization", bearer)
                .header("Content-Type", "application/json")
                .bodyValue("{\"code\":\"visitor-secret\"}")
                .exchange().expectStatus().isEqualTo(503);
        assertThat(communityCalls.get()).isEqualTo(before + 1);
    }

    @Test
    void visitorValidationRejectsMissingAndInvalidJwtBeforeRouting() {
        int before = communityCalls.get();
        webTestClient.post().uri(VISITOR_VALIDATION_PATH).bodyValue("{}")
                .exchange().expectStatus().isUnauthorized();
        webTestClient.post().uri(VISITOR_VALIDATION_PATH)
                .header("Authorization", "Bearer malformed").bodyValue("{}")
                .exchange().expectStatus().isUnauthorized();
        assertThat(communityCalls.get()).isEqualTo(before);

        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        webTestClient.put().uri(VISITOR_VALIDATION_PATH)
                .header("Authorization", bearer).bodyValue("{}")
                .exchange().expectStatus().isNotFound();
        assertThat(communityCalls.get()).isEqualTo(before);
    }

    @Test
    void visitorInvitationListPreservesBearerResponseAndNoStore() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String responseBody = "[{\"invitationId\":\"" + INVITATION_ID + "\",\"status\":\"ACTIVE\"}]";
        communityResponse.set(new DownstreamResponse(200, responseBody,
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));

        int before = communityCalls.get();
        webTestClient.get().uri(VISITOR_INVITATIONS_PATH).header("Authorization", bearer)
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().json(responseBody);

        assertThat(communityCalls.get()).isEqualTo(before + 1);
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("GET", VISITOR_INVITATIONS_PATH, bearer));
    }

    @Test
    void visitorHistoryRoutesExactGetWithBearerAndWithoutClientInternalKey() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String body = "{\"content\":[],\"page\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0}";
        communityResponse.set(new DownstreamResponse(200, body,
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));
        int before = communityCalls.get();
        webTestClient.get().uri(VISITOR_HISTORY_PATH + "?from=2026-11-09&page=0")
                .header("Authorization", bearer).header("X-Internal-Key", "client-forged")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().json(body);
        assertThat(communityCalls.get()).isEqualTo(before + 1);
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("GET", VISITOR_HISTORY_PATH, bearer));
        assertThat(lastCommunityQuery.get()).isEqualTo("from=2026-11-09&page=0");
        assertThat(lastCommunityHeaders.get()).doesNotContainKey("X-Internal-Key");
        webTestClient.get().uri(VISITOR_HISTORY_PATH).exchange().expectStatus().isUnauthorized();
        webTestClient.post().uri(VISITOR_HISTORY_PATH).header("Authorization", bearer)
                .bodyValue("{}").exchange().expectStatus().isNotFound();
    }

    @Test
    void visitorInvitationDetailPreservesPathVariablesAndResponse() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String responseBody = "{\"invitationId\":\"" + INVITATION_ID + "\",\"status\":\"PROGRAMMED\"}";
        communityResponse.set(new DownstreamResponse(200, responseBody,
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));

        int before = communityCalls.get();
        webTestClient.get().uri(VISITOR_INVITATION_PATH).header("Authorization", bearer)
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().json(responseBody);

        assertThat(communityCalls.get()).isEqualTo(before + 1);
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("GET", VISITOR_INVITATION_PATH, bearer));
    }

    @Test
    void visitorInvitationCodePreservesSuccessGoneAndNoStore() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        communityResponse.set(new DownstreamResponse(200, "{\"code\":\"visitor-code\"}",
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));

        webTestClient.get().uri(VISITOR_INVITATION_CODE_PATH).header("Authorization", bearer)
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().jsonPath("$.code").isEqualTo("visitor-code");
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("GET", VISITOR_INVITATION_CODE_PATH, bearer));

        communityResponse.set(new DownstreamResponse(410,
                "{\"message\":\"El código de la invitación ya no está disponible.\"}",
                Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));
        webTestClient.get().uri(VISITOR_INVITATION_CODE_PATH).header("Authorization", bearer)
                .exchange().expectStatus().isEqualTo(410)
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().jsonPath("$.message")
                .isEqualTo("El código de la invitación ya no está disponible.");
    }

    @Test
    void visitorInvitationDownstreamFunctionalErrorsArePreserved() {
        String token = token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        for (int status : new int[] {400, 401, 403, 404, 410, 500, 502, 503, 504}) {
            communityResponse.set(new DownstreamResponse(status, "{\"status\":" + status + "}",
                    Map.of("Content-Type", "application/json", "Cache-Control", "no-store")));
            int before = communityCalls.get();
            webTestClient.get().uri(VISITOR_INVITATION_CODE_PATH)
                    .headers(headers -> headers.setBearerAuth(token))
                    .exchange().expectStatus().isEqualTo(status)
                    .expectHeader().valueEquals("Cache-Control", "no-store")
                    .expectBody().jsonPath("$.status").isEqualTo(status);
            int expectedAttempts = status >= 500 ? 4 : 1;
            assertThat(communityCalls.get()).isEqualTo(before + expectedAttempts);
        }
    }

    @Test
    void visitorInvitationRoutesRejectMissingInvalidJwtAndUnsupportedMethods() {
        int before = communityCalls.get();
        webTestClient.get().uri(VISITOR_INVITATIONS_PATH).exchange().expectStatus().isUnauthorized();
        webTestClient.get().uri(VISITOR_INVITATIONS_PATH)
                .header("Authorization", "Bearer malformed")
                .exchange().expectStatus().isUnauthorized();

        String token = token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        webTestClient.post().uri(VISITOR_INVITATION_PATH)
                .headers(headers -> headers.setBearerAuth(token))
                .bodyValue("{}").exchange().expectStatus().isNotFound();
        webTestClient.put().uri(VISITOR_INVITATIONS_PATH)
                .headers(headers -> headers.setBearerAuth(token))
                .bodyValue("{}").exchange().expectStatus().isNotFound();
        webTestClient.get().uri(VISITOR_INVITATION_CODE_PATH + "/extra")
                .headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isNotFound();
        assertThat(communityCalls.get()).isEqualTo(before);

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
    void apartmentCensusGetForwardsToCommunityService() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        String path = "/api/complexes/" + COMPLEX_ID + "/census";
        int communityBefore = communityCalls.get();

        webTestClient.get().uri(path).header("Authorization", bearer)
                .exchange().expectStatus().isNoContent();

        assertThat(communityCalls.get()).isEqualTo(communityBefore + 1);
        assertThat(lastCommunityForwarded.get())
                .isEqualTo(new ForwardedRequest("GET", path, bearer));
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
    void existingCommunityRoutesRemainRoutable() {
        String bearer = "Bearer " + token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        Map<String, String> requests = Map.of(
                "/api/community/me", "GET",
                "/api/community/conjuntos/codigo/ABC123", "GET",
                "/api/community/solicitudes-vinculacion", "POST",
                "/api/community/solicitudes-vinculacion/" + INVITATION_ID, "GET"
        );
        for (Map.Entry<String, String> request : requests.entrySet()) {
            int before = communityCalls.get();
            webTestClient.method(org.springframework.http.HttpMethod.valueOf(request.getValue()))
                    .uri(request.getKey()).header("Authorization", bearer)
                    .exchange().expectStatus().isNoContent();
            assertThat(communityCalls.get()).isEqualTo(before + 1);
            assertThat(lastCommunityForwarded.get())
                    .isEqualTo(new ForwardedRequest(request.getValue(), request.getKey(), bearer));
        }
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
    void actuatorEndpointsRejectValidJwtWithoutAdminRole() {
        String bearer = token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        for (String path : new String[] {
                "/actuator/gateway/routes", "/actuator/metrics", "/actuator/prometheus",
                "/actuator/info", "/actuator/circuitbreakers"
        }) {
            webTestClient.get().uri(path).headers(headers -> headers.setBearerAuth(bearer))
                    .exchange().expectStatus().isForbidden();
        }
        for (HttpMethod method : new HttpMethod[] { HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE }) {
            webTestClient.method(method).uri("/actuator/gateway/routes")
                    .headers(headers -> headers.setBearerAuth(bearer))
                    .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                    .exchange().expectStatus().isForbidden();
        }
    }

    @Test
    void actuatorAdminRoleCanReadExposedEndpointsButGatewayEndpointIsDisabled() {
        String adminBearer = token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300),
                Map.of("https://urbanguard.com/rol", "ADMIN"));
        webTestClient.get().uri("/actuator/metrics").headers(headers -> headers.setBearerAuth(adminBearer))
                .exchange().expectStatus().isOk();
        webTestClient.post().uri("/actuator/gateway/routes")
                .headers(headers -> headers.setBearerAuth(adminBearer))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}")
                .exchange().expectStatus().isNotFound();
    }

    @Test
    void internalKeyIsRemovedByGlobalDefaultFilterWithoutPerRouteDuplication() {
        assertThat(gatewayProperties.getDefaultFilters())
                .anySatisfy(filter -> {
                    assertThat(filter.getName()).isEqualTo("RemoveRequestHeader");
                    assertThat(filter.getArgs()).containsValue("X-Internal-Key");
                });
        assertThat(gatewayProperties.getRoutes())
                .allSatisfy(route -> {
                    if (route.getFilters() != null) {
                        assertThat(route.getFilters())
                                .noneMatch(filter -> "RemoveRequestHeader".equals(filter.getName()));
                    }
                });
    }

    @Test
    void routeWithoutExplicitFilterNoLongerForwardsClientInternalKey() {
        String bearer = token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        lastNotificationInternalKey.set("not-called");
        webTestClient.get().uri("/api/notifications")
                .headers(headers -> {
                    headers.setBearerAuth(bearer);
                    headers.set("X-Internal-Key", "clave-inyectada-por-cliente");
                })
                .exchange().expectStatus().isNoContent();
        assertThat(lastNotificationInternalKey.get()).isNull();
    }

    @Test
    void configuredCorsOriginCanPreflightVisitorGetAndPostWithoutBearer() {
        assertThat(gatewayCors.getCorsConfigurations()).containsKey("/**");
        assertThat(gatewayCors.getCorsConfigurations().get("/**").getAllowedOrigins())
                .contains("http://localhost:3000");
        assertThat(gatewayCors.getCorsConfigurations().get("/**").getAllowedMethods())
                .contains("GET", "POST");
        assertThat(gatewayCors.getCorsConfigurations().get("/**").getAllowedHeaders())
                .contains("Authorization", "Content-Type");
        WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build()
                .options().uri(VISITOR_VALIDATION_PATH)
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:3000");
        webTestClient.get().uri(VISITOR_INVITATIONS_PATH).exchange().expectStatus().isUnauthorized();
    }

    @Test
    void configuredCorsOriginCanPreflightUnitRenamePatchWithoutBearer() {
        assertThat(gatewayCors.getCorsConfigurations().get("/**").getAllowedMethods()).contains("PATCH");
        WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build()
                .options().uri(UNIT_RENAME_PATH)
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "PATCH")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:3000");
        webTestClient.patch().uri(UNIT_RENAME_PATH)
                .header("Content-Type", "application/json")
                .bodyValue("{\"identifier\":\"A-101\"}")
                .exchange().expectStatus().isUnauthorized();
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
    void visitorInvitationTransportFailureUsesFallbackForGetAndPost() {
        String token = token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300));
        failCommunity.set(true);
        try {
            webTestClient.get().uri(VISITOR_INVITATIONS_PATH)
                    .headers(headers -> headers.setBearerAuth(token))
                    .exchange().expectStatus().isEqualTo(503);
            webTestClient.post().uri(VISITOR_INVITATIONS_PATH)
                    .headers(headers -> headers.setBearerAuth(token))
                    .bodyValue("{}").exchange().expectStatus().isEqualTo(503);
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

    @Test
    void invalidCorrelationIdIsReplacedWithGeneratedUuid() {
        webTestClient.get().uri("/api/unknown-route")
                .headers(headers -> {
                    headers.setBearerAuth(token(ISSUER, AUDIENCE, SIGNING_KEY, Instant.now().plusSeconds(300)));
                    headers.set("X-Correlation-ID", "bad id con espacios");
                })
                .exchange().expectStatus().isNotFound()
                .expectHeader().valueMatches("X-Correlation-ID",
                        "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("gateway-test-key").generate();
        } catch (Exception exception) {
            throw new IllegalStateException("Could not generate test signing key", exception);
        }
    }

    private static String token(String issuer, String audience, RSAKey key, Instant expiresAt) {
        return token(issuer, audience, key, expiresAt, Map.of());
    }

    private static String token(String issuer, String audience, RSAKey key, Instant expiresAt,
            Map<String, Object> extraClaims) {
        try {
            JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                    .issuer(issuer).audience(audience).subject("auth0|gateway-test-user")
                    .issueTime(new Date()).expirationTime(Date.from(expiresAt));
            extraClaims.forEach(claims::claim);
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(SIGNING_KEY.getKeyID()).build(), claims.build());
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
                byte[] requestBody = exchange.getRequestBody().readAllBytes();
                communityCalls.incrementAndGet();
                if (failCommunity.get()) {
                    exchange.close();
                    return;
                }
                lastCommunityForwarded.set(new ForwardedRequest(exchange.getRequestMethod(),
                        exchange.getRequestURI().getRawPath(),
                        exchange.getRequestHeaders().getFirst("Authorization")));
                lastCommunityQuery.set(exchange.getRequestURI().getRawQuery());
                lastCommunityBody.set(new String(requestBody, StandardCharsets.UTF_8));
                Map<String, String> forwardedHeaders = new HashMap<>();
                for (String header : new String[] {
                        "Content-Type", "X-Gateway-Source", "X-User-Id", "X-User-Roles",
                        "Idempotency-Key", "X-Internal-Key"
                }) {
                    String value = exchange.getRequestHeaders().getFirst(header);
                    if (value != null) {
                        forwardedHeaders.put(header, value);
                    }
                }
                lastCommunityHeaders.set(forwardedHeaders);

                DownstreamResponse configuredResponse = communityResponse.get();
                if (configuredResponse != null) {
                    configuredResponse.headers().forEach((name, value) ->
                            exchange.getResponseHeaders().set(name, value));
                    byte[] body = configuredResponse.body().getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(configuredResponse.status(), body.length);
                    try (var output = exchange.getResponseBody()) {
                        output.write(body);
                    }
                    return;
                }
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
                lastIdentityBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                lastIdentityContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
                lastIdentityInternalKey.set(exchange.getRequestHeaders().getFirst("X-Internal-Key"));
                lastIdentityForwarded.set(new ForwardedRequest(exchange.getRequestMethod(),
                        exchange.getRequestURI().getRawPath(),
                        exchange.getRequestHeaders().getFirst("Authorization")));
                identityCalls.incrementAndGet();
                exchange.sendResponseHeaders(identityStatus.get(), -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start local identity downstream", exception);
        }
    }

    private static HttpServer startNotificationDownstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                exchange.getRequestBody().readAllBytes();
                lastNotificationInternalKey.set(exchange.getRequestHeaders().getFirst("X-Internal-Key"));
                lastNotificationForwarded.set(new ForwardedRequest(exchange.getRequestMethod(),
                        exchange.getRequestURI().getRawPath(),
                        exchange.getRequestHeaders().getFirst("Authorization")));
                notificationCalls.incrementAndGet();
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start local notification downstream", exception);
        }
    }

    private static HttpServer startSecurityDownstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                securityCalls.incrementAndGet();
                lastSecurityBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                lastSecurityQuery.set(exchange.getRequestURI().getRawQuery());
                lastSecurityInternalKey.set(exchange.getRequestHeaders().getFirst("X-Internal-Key"));
                lastSecurityIdempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
                lastSecurityForwarded.set(new ForwardedRequest(exchange.getRequestMethod(),
                        exchange.getRequestURI().getRawPath(), exchange.getRequestHeaders().getFirst("Authorization")));
                if (failSecurity.get()) { exchange.close(); return; }
                byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(securityStatus.get(), body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start local security downstream", exception);
        }
    }

    private record ForwardedRequest(String method, String path, String authorization) {
    }

    private record DownstreamResponse(int status, String body, Map<String, String> headers) {
    }
}
