package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsStatusHistory;
import co.edu.unicauca.community_service.entity.PqrsType;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.PqrsIdempotencyRepository;
import co.edu.unicauca.community_service.repository.PqrsRepository;
import co.edu.unicauca.community_service.repository.PqrsStatusHistoryRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.service.PqrsTransaction;
import co.edu.unicauca.community_service.dto.request.CreatePqrsRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("prototype")
class PqrsPostgresTests {
    private static final Instant NOW = Instant.parse("2026-10-28T15:00:00Z");
    private static final UUID USER = UUID.fromString("e1acaaf6-29cd-4781-88aa-9a37480307ef");
    private static final String TOKEN = "pqrs-jwt";
    private static final String KEY = "pqrs-create-1";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("AUTH0_ISSUER_URI", () -> "https://issuer.test/");
        registry.add("AUTH0_AUDIENCE", () -> "urbanguard-test");
        registry.add("IDENTITY_SERVICE_BASE_URL", () -> "http://identity.test");
        registry.add("JOIN_CODE_HMAC_SECRET", () -> "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        registry.add("VISITOR_TOKEN_ENCRYPTION_KEY", () -> "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ResidentialComplexRepository complexes;
    @Autowired MembershipRepository memberships;
    @Autowired PqrsRepository pqrs;
    @Autowired PqrsStatusHistoryRepository history;
    @Autowired PqrsIdempotencyRepository keys;
    @Autowired JdbcTemplate jdbc;
    @Autowired PqrsTransaction transaction;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identity;
    @MockitoBean(name = "pqrsClock") Clock clock;
    @MockitoBean RabbitTemplate rabbit;

    @BeforeEach
    void setUp() {
        keys.deleteAll();
        pqrs.deleteAll();
        memberships.deleteAll();
        complexes.deleteAll();
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256").subject("auth0|resident")
                .audience(List.of("urbanguard-test"))
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());
        when(identity.currentUserId(TOKEN)).thenReturn(USER);
        when(clock.instant()).thenReturn(NOW);
    }

    @Test
    void createsEachTypeWithServerIdentityStatusAndNormalizedText() throws Exception {
        UUID complexId = residentComplex("A").getId();
        for (PqrsType type : PqrsType.values()) {
            JsonNode result = create(complexId, "key-" + type, body(type.name(), "  Luz dañada  ", "  Revisar luminaria  "));
            assertThat(result.size()).isEqualTo(6);
            assertThat(result.get("type").asText()).isEqualTo(type.name());
            assertThat(result.get("subject").asText()).isEqualTo("Luz dañada");
            assertThat(result.get("description").asText()).isEqualTo("Revisar luminaria");
            assertThat(result.get("status").asText()).isEqualTo("SUBMITTED");
            assertThat(result.get("createdAt").asText()).isEqualTo(NOW.toString());
            var stored = pqrs.findById(UUID.fromString(result.get("id").asText())).orElseThrow();
            assertThat(stored.getAuthorId()).isEqualTo(USER);
            assertThat(stored.getComplex().getId()).isEqualTo(complexId);
            assertThat(stored.getType()).isEqualTo(type);
            assertThat(stored.getStatus()).isEqualTo(PqrsStatus.SUBMITTED);
            assertThat(stored.getSubject()).isEqualTo("Luz dañada");
            assertThat(stored.getDescription()).isEqualTo("Revisar luminaria");
        }
        assertThat(pqrs.count()).isEqualTo(4);
        verify(rabbit, times(4)).convertAndSend(anyString(), anyString(), any(Object.class));
    }

    @Test
    void onlyResidentOfRequestedComplexCanCreateAndMissingComplexIs404() throws Exception {
        UUID admin = complexWithRole("Admin", MembershipRole.ADMIN).getId();
        UUID guard = complexWithRole("Guard", MembershipRole.GUARD).getId();
        UUID resident = residentComplex("Resident").getId();
        UUID other = complexes.save(new ResidentialComplex("No member", "Street", "Popayán", 10)).getId();
        for (UUID forbidden : List.of(admin, guard, other)) {
            mvc.perform(request(forbidden, KEY, body("PETITION", "Asunto", "Detalle")))
                    .andExpect(status().isForbidden());
        }
        memberships.deleteAll();
        mvc.perform(request(resident, KEY, body("PETITION", "Asunto", "Detalle")))
                .andExpect(status().isForbidden());
        mvc.perform(request(UUID.randomUUID(), KEY, body("PETITION", "Asunto", "Detalle")))
                .andExpect(status().isNotFound());
        assertThat(pqrs.count()).isZero();
    }

    @Test
    void multipleResidentMembershipsAreScopedToChosenComplex() throws Exception {
        UUID first = residentComplex("First").getId();
        UUID second = residentComplex("Second").getId();
        UUID third = complexes.save(new ResidentialComplex("Third", "Street", "Popayán", 10)).getId();
        create(first, KEY, body("PETITION", "Asunto", "Detalle"));
        create(second, KEY, body("PETITION", "Asunto", "Detalle"));
        mvc.perform(request(third, KEY, body("PETITION", "Asunto", "Detalle")))
                .andExpect(status().isForbidden());
        assertThat(pqrs.findAll()).extracting(p -> p.getComplex().getId())
                .containsExactlyInAnyOrder(first, second);
    }

    @Test
    void sameKeyIsIndependentForTwoResidentsOfOneComplex() throws Exception {
        ResidentialComplex complex = residentComplex("A");
        UUID otherUser = UUID.randomUUID();
        memberships.save(new Membership(otherUser, complex, MembershipRole.RESIDENT, "2"));
        JsonNode first = create(complex.getId(), KEY, body("PETITION", "Asunto", "Detalle"));
        when(identity.currentUserId(TOKEN)).thenReturn(otherUser);
        JsonNode second = create(complex.getId(), KEY, body("PETITION", "Asunto", "Detalle"));
        assertThat(second.get("id").asText()).isNotEqualTo(first.get("id").asText());
        assertThat(pqrs.findAll()).extracting(p -> p.getAuthorId())
                .containsExactlyInAnyOrder(USER, otherUser);
        assertThat(keys.count()).isEqualTo(2);
    }

    @Test
    void invalidJwtAndMissingKeyAreRejectedWithoutWriting() throws Exception {
        UUID complexId = residentComplex("A").getId();
        mvc.perform(post("/api/complexes/{complexId}/pqrs", complexId)
                .contentType("application/json").content(body("PETITION", "Asunto", "Detalle")))
                .andExpect(status().isUnauthorized());
        for (String key : new String[] {null, "", "   ", "a".repeat(129)}) {
            mvc.perform(request(complexId, key, body("PETITION", "Asunto", "Detalle")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Idempotency-Key inválida"));
        }
        assertThat(pqrs.count()).isZero();
    }

    @Test
    void strictDtoAndNormalizedLengthsRejectInvalidInputsAndImpersonation() throws Exception {
        UUID complexId = residentComplex("A").getId();
        for (String invalid : List.of(
                "{}", body("INVALID", "Asunto", "Detalle"),
                body("PETITION", null, "Detalle"), body("PETITION", "   ", "Detalle"),
                body("PETITION", "a".repeat(121), "Detalle"),
                body("PETITION", "Asunto", null), body("PETITION", "Asunto", "   "),
                body("PETITION", "Asunto", "d".repeat(2001)),
                "{\"type\":\"PETITION\",\"subject\":\"A\",\"description\":\"B\",\"authorId\":\""
                        + UUID.randomUUID() + "\"}")) {
            mvc.perform(request(complexId, KEY, invalid)).andExpect(status().isBadRequest());
        }
        create(complexId, "max", body("PETITION", "  " + "a".repeat(120) + "  ",
                "  " + "d".repeat(2000) + "  "));
        assertThat(pqrs.count()).isEqualTo(1);
    }

    @Test
    void replayUsesCanonicalTextAndOriginalResponseAndDifferentKeysPermitDuplicates() throws Exception {
        UUID complexId = residentComplex("A").getId();
        JsonNode first = create(complexId, KEY, body("PETITION", "  Luz dañada  ", "  Revisar  "));
        JsonNode replay = create(complexId, KEY, body("PETITION", "Luz dañada", "Revisar"));
        assertThat(replay).isEqualTo(first);
        JsonNode second = create(complexId, "another-key", body("PETITION", "Luz dañada", "Revisar"));
        assertThat(second.get("id").asText()).isNotEqualTo(first.get("id").asText());
        assertThat(pqrs.count()).isEqualTo(2);
        assertThat(keys.count()).isEqualTo(2);
        verify(rabbit, times(2)).convertAndSend(anyString(), anyString(), any(Object.class));
    }

    @Test
    void sameKeyDifferentTypeSubjectOrDescriptionReturnsConflictWithoutLeak() throws Exception {
        UUID complexId = residentComplex("A").getId();
        create(complexId, KEY, body("PETITION", "Asunto", "Detalle"));
        for (String changed : List.of(body("CLAIM", "Asunto", "Detalle"),
                body("PETITION", "Otro", "Detalle"), body("PETITION", "Asunto", "Otro"))) {
            mvc.perform(request(complexId, KEY, changed)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("IDEMPOTENCY_CONFLICT"))
                    .andExpect(jsonPath("$.path").exists());
        }
        assertThat(pqrs.count()).isEqualTo(1);
        verify(rabbit, times(1)).convertAndSend(anyString(), anyString(), any(Object.class));
    }

    @Test
    void canonicalFingerprintDistinguishesFieldBoundariesAndPreservesUnicode() throws Exception {
        UUID complexId = residentComplex("A").getId();
        JsonNode first = create(complexId, KEY, body("PETITION", "  Área|B  ", "C"));
        assertThat(first.get("subject").asText()).isEqualTo("Área|B");
        assertThat(create(complexId, KEY, body("PETITION", "Área|B", "C"))).isEqualTo(first);
        mvc.perform(request(complexId, KEY, body("PETITION", "Área", "B|C")))
                .andExpect(status().isConflict());
        assertThat(pqrs.count()).isEqualTo(1);
    }

    @Test
    void expiredLedgerIsCleanedWithoutDeletingPqrs() throws Exception {
        UUID complexId = residentComplex("A").getId();
        JsonNode original = create(complexId, KEY, body("PETITION", "Asunto", "Detalle"));
        assertThat(keys.findAll().getFirst().getExpiresAt()).isEqualTo(NOW.plusSeconds(7 * 24 * 3600));
        when(clock.instant()).thenReturn(NOW.plusSeconds(8 * 24 * 3600));
        JsonNode afterExpiry = create(complexId, KEY, body("PETITION", "Asunto", "Detalle"));
        assertThat(afterExpiry.get("id").asText()).isNotEqualTo(original.get("id").asText());
        assertThat(pqrs.count()).isEqualTo(2);
        assertThat(keys.count()).isEqualTo(1);
    }

    @Test
    void concurrentSameKeyProducesOnePqrsAndDifferentContentConflicts() throws Exception {
        UUID complexId = residentComplex("A").getId();
        var pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            var one = pool.submit(() -> {
                start.await();
                return mvc.perform(request(complexId, KEY, body("PETITION", "Asunto", "Detalle")))
                        .andReturn().getResponse();
            });
            var two = pool.submit(() -> {
                start.await();
                return mvc.perform(request(complexId, KEY, body("PETITION", "Asunto", "Detalle")))
                        .andReturn().getResponse();
            });
            releaseAfterBothInsertsBlock(start);
            var first = one.get(15, TimeUnit.SECONDS);
            var second = two.get(15, TimeUnit.SECONDS);
            assertThat(first.getStatus()).isEqualTo(201);
            assertThat(second.getStatus()).isEqualTo(201);
            assertThat(mapper.readTree(first.getContentAsString())).isEqualTo(mapper.readTree(second.getContentAsString()));
            assertThat(pqrs.count()).isEqualTo(1);
            assertThat(keys.count()).isEqualTo(1);
            verify(rabbit, times(1)).convertAndSend(anyString(), anyString(), any(Object.class));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentSameKeyWithDifferentContentCreatesOneAndConflictsOne() throws Exception {
        UUID complexId = residentComplex("A").getId();
        var pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            var one = pool.submit(() -> {
                start.await();
                return mvc.perform(request(complexId, KEY, body("PETITION", "Asunto A", "Detalle")))
                        .andReturn().getResponse();
            });
            var two = pool.submit(() -> {
                start.await();
                return mvc.perform(request(complexId, KEY, body("PETITION", "Asunto B", "Detalle")))
                        .andReturn().getResponse();
            });
            releaseAfterBothInsertsBlock(start);
            var first = one.get(15, TimeUnit.SECONDS);
            var second = two.get(15, TimeUnit.SECONDS);
            assertThat(List.of(first.getStatus(), second.getStatus())).containsExactlyInAnyOrder(201, 409);
            assertThat(pqrs.count()).isEqualTo(1);
            assertThat(keys.count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void ledgerFailureRollsBackPqrsAndKeyTogether() {
        UUID complexId = residentComplex("A").getId();
        CreatePqrsRequest body = new CreatePqrsRequest(PqrsType.PETITION, "Asunto", "Detalle");
        assertThatThrownBy(() -> transaction.create(complexId, USER, KEY, "invalid-hash", body, NOW))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(pqrs.count()).isZero();
        assertThat(keys.count()).isZero();
    }

    @Test
    void brokerFailureDoesNotFailOrRollBackPqrsCreation() throws Exception {
        UUID complexId = residentComplex("A").getId();
        org.mockito.Mockito.doThrow(new AmqpException("broker unavailable"))
                .when(rabbit).convertAndSend(anyString(), anyString(), any(Object.class));

        JsonNode created = create(complexId, KEY, body("PETITION", "Asunto", "Detalle"));

        assertThat(created.get("status").asText()).isEqualTo("SUBMITTED");
        assertThat(pqrs.count()).isEqualTo(1);
        assertThat(keys.count()).isEqualTo(1);
    }

    private void releaseAfterBothInsertsBlock(CountDownLatch start) throws Exception {
        try (Connection lock = jdbc.getDataSource().getConnection()) {
            lock.setAutoCommit(false);
            try (Statement statement = lock.createStatement()) {
                statement.execute("LOCK TABLE pqrs IN SHARE MODE");
            }
            start.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            int blocked;
            do {
                blocked = jdbc.queryForObject("select count(*) from pg_stat_activity "
                        + "where datname = current_database() and wait_event_type = 'Lock' "
                        + "and lower(query) like 'insert into pqrs%'", Integer.class);
                if (blocked == 2) break;
                Thread.sleep(25);
            } while (System.nanoTime() < deadline);
            assertThat(blocked).as("both requests reached the Pqrs insert after idempotency lookup")
                    .isEqualTo(2);
            lock.commit();
        }
    }

    @Test
    void migrationChecksAndForeignKeysRejectInvalidRows() {
        UUID complexId = residentComplex("A").getId();
        String sql = "insert into pqrs(id,complex_id,author_id,type,subject,description,status,created_at) "
                + "values (?,?,?,?,?,?,?,?)";
        Object[] valid = {UUID.randomUUID(), complexId, USER, "PETITION", "Asunto", "Detalle", "SUBMITTED",
                java.sql.Timestamp.from(NOW)};
        jdbc.update(sql, valid);
        for (Object[] invalid : List.of(
                row(UUID.randomUUID(), complexId, "UNAPPROVED", "Asunto", "Detalle", "SUBMITTED"),
                row(UUID.randomUUID(), complexId, "PETITION", "   ", "Detalle", "SUBMITTED"),
                row(UUID.randomUUID(), complexId, "PETITION", "Asunto", "   ", "SUBMITTED"),
                row(UUID.randomUUID(), complexId, "PETITION", "Asunto", "Detalle", "UNAPPROVED"),
                row(UUID.randomUUID(), UUID.randomUUID(), "PETITION", "Asunto", "Detalle", "SUBMITTED"))) {
            assertThatThrownBy(() -> jdbc.update(sql, invalid)).isInstanceOf(DataIntegrityViolationException.class);
        }
        UUID secondPqrs = UUID.randomUUID();
        jdbc.update(sql, secondPqrs, complexId, USER, "PETITION", "Otro", "Detalle", "SUBMITTED",
                java.sql.Timestamp.from(NOW));
        String ledgerSql = "insert into pqrs_idempotency "
                + "(id,complex_id,author_id,idempotency_key,fingerprint,pqrs_id,created_at,expires_at) "
                + "values (?,?,?,?,?,?,?,?)";
        Object[] ledger = {UUID.randomUUID(), complexId, USER, KEY, "a".repeat(64), valid[0],
                java.sql.Timestamp.from(NOW), java.sql.Timestamp.from(NOW.plusSeconds(604800))};
        jdbc.update(ledgerSql, ledger);
        assertThatThrownBy(() -> jdbc.update(ledgerSql, UUID.randomUUID(), complexId, USER, KEY,
                "a".repeat(64), secondPqrs, java.sql.Timestamp.from(NOW),
                java.sql.Timestamp.from(NOW.plusSeconds(604800))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(ledgerSql, UUID.randomUUID(), complexId, USER, "other-key",
                "a".repeat(64), UUID.randomUUID(), java.sql.Timestamp.from(NOW),
                java.sql.Timestamp.from(NOW.plusSeconds(604800))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success=true", Integer.class))
                .isEqualTo(14);
    }

    @Test
    void statusConstraintAcceptsEveryApprovedStatusAndRejectsUnknownStatus() {
        UUID complexId = residentComplex("V11").getId();
        for (PqrsStatus value : PqrsStatus.values()) {
            insertPqrs(UUID.randomUUID(), complexId, USER, value, PqrsType.PETITION, NOW);
        }
        assertThat(pqrs.count()).isEqualTo(6);
        assertThatThrownBy(() -> jdbc.update("insert into pqrs "
                        + "(id,complex_id,author_id,type,subject,description,status,created_at) "
                        + "values (?,?,?,?,?,?,?,?)", UUID.randomUUID(), complexId, USER,
                        "PETITION", "Asunto", "Detalle", "UNKNOWN", java.sql.Timestamp.from(NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void mineIsOrderedAndScopedToAuthorAndComplexWithExactSummary() throws Exception {
        UUID first = residentComplex("Mine-A").getId();
        UUID second = residentComplex("Mine-B").getId();
        UUID other = UUID.randomUUID();
        memberships.save(new Membership(other, complexes.findById(first).orElseThrow(), MembershipRole.RESIDENT, "2"));
        UUID old = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID tiedLow = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID tiedHigh = UUID.fromString("00000000-0000-0000-0000-000000000003");
        insertPqrs(old, first, USER, PqrsStatus.SUBMITTED, PqrsType.PETITION, NOW.minusSeconds(60));
        insertPqrs(tiedLow, first, USER, PqrsStatus.IN_REVIEW, PqrsType.CLAIM, NOW);
        insertPqrs(tiedHigh, first, USER, PqrsStatus.CLOSED, PqrsType.COMPLAINT, NOW);
        insertPqrs(UUID.randomUUID(), first, other, PqrsStatus.SUBMITTED, PqrsType.PETITION, NOW);
        insertPqrs(UUID.randomUUID(), second, USER, PqrsStatus.SUBMITTED, PqrsType.PETITION, NOW);

        JsonNode result = list(first, "");
        assertThat(result.size()).isEqualTo(3);
        assertThat(result.get(0).get("id").asText()).isEqualTo(tiedHigh.toString());
        assertThat(result.get(1).get("id").asText()).isEqualTo(tiedLow.toString());
        assertThat(result.get(2).get("id").asText()).isEqualTo(old.toString());
        assertThat(result.get(0).size()).isEqualTo(5);
        assertThat(result.get(0).has("description")).isFalse();
        assertThat(result.get(0).has("authorId")).isFalse();
        assertThat(result.get(0).has("complexId")).isFalse();
        assertThat(result.get(0).get("status").asText()).isEqualTo("CLOSED");
        assertThat(list(second, "").size()).isEqualTo(1);
    }

    @Test
    void mineSupportsEveryStatusAndTypeAndCombinesFiltersWithAnd() throws Exception {
        UUID complexId = residentComplex("Filters").getId();
        for (PqrsStatus value : PqrsStatus.values()) {
            insertPqrs(UUID.randomUUID(), complexId, USER, value, PqrsType.PETITION, NOW);
        }
        for (PqrsType value : PqrsType.values()) {
            insertPqrs(UUID.randomUUID(), complexId, USER, PqrsStatus.IN_PROGRESS, value, NOW);
        }
        for (PqrsStatus value : PqrsStatus.values()) {
            assertThat(list(complexId, "?status=" + value).size())
                    .isEqualTo(value == PqrsStatus.IN_PROGRESS ? 5 : 1);
        }
        for (PqrsType value : PqrsType.values()) {
            assertThat(list(complexId, "?type=" + value).size())
                    .isEqualTo(value == PqrsType.PETITION ? 7 : 1);
        }
        assertThat(list(complexId, "").size()).isEqualTo(10);
        assertThat(list(complexId, "?status=CLOSED&type=CLAIM").size()).isZero();
        assertThat(list(complexId, "?status=IN_PROGRESS&type=CLAIM").size()).isEqualTo(1);
        mvc.perform(get("/api/complexes/{complexId}/pqrs/mine?status=BAD", complexId)
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mvc.perform(get("/api/complexes/{complexId}/pqrs/mine?type=BAD", complexId)
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mvc.perform(get("/api/complexes/{complexId}/pqrs/mine?status=", complexId)
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mvc.perform(get("/api/complexes/{complexId}/pqrs/mine?type=", complexId)
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void detailReturnsOwnHistoryWithoutAdminDataAndHidesForeignRows() throws Exception {
        UUID first = residentComplex("Detail-A").getId();
        UUID second = residentComplex("Detail-B").getId();
        UUID own = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        UUID otherComplex = UUID.randomUUID();
        insertPqrs(own, first, USER, PqrsStatus.RESOLVED, PqrsType.CLAIM, NOW.minusSeconds(120));
        insertPqrs(foreign, first, UUID.randomUUID(), PqrsStatus.SUBMITTED, PqrsType.PETITION, NOW);
        insertPqrs(otherComplex, second, USER, PqrsStatus.SUBMITTED, PqrsType.PETITION, NOW);
        UUID adminId = UUID.randomUUID();
        UUID earlierId = UUID.randomUUID();
        UUID laterId = UUID.randomUUID();
        history.saveAndFlush(new PqrsStatusHistory(laterId, own, PqrsStatus.IN_PROGRESS,
                PqrsStatus.RESOLVED, "Se solucionó", adminId, NOW.minusSeconds(30)));
        history.saveAndFlush(new PqrsStatusHistory(earlierId, own, PqrsStatus.SUBMITTED,
                PqrsStatus.IN_PROGRESS, "Estamos revisando", adminId, NOW.minusSeconds(90)));
        history.saveAndFlush(new PqrsStatusHistory(UUID.randomUUID(), foreign, PqrsStatus.SUBMITTED,
                PqrsStatus.IN_PROGRESS, "Comentario de otro residente", adminId, NOW));
        String path = "/api/complexes/{complexId}/pqrs/{pqrsId}";
        String body = mvc.perform(get(path, first, own).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store"))
                .andReturn().getResponse().getContentAsString();
        JsonNode detail = mapper.readTree(body);
        assertThat(detail.size()).isEqualTo(7);
        assertThat(detail.get("description").asText()).isEqualTo("Detalle");
        assertThat(detail.get("status").asText()).isEqualTo("RESOLVED");
        assertThat(detail.get("history").size()).isEqualTo(2);
        JsonNode firstUpdate = detail.get("history").get(0);
        assertThat(firstUpdate.size()).isEqualTo(5);
        assertThat(firstUpdate.get("id").asText()).isEqualTo(earlierId.toString());
        assertThat(firstUpdate.get("fromStatus").asText()).isEqualTo("SUBMITTED");
        assertThat(firstUpdate.get("toStatus").asText()).isEqualTo("IN_PROGRESS");
        assertThat(firstUpdate.get("response").asText()).isEqualTo("Estamos revisando");
        assertThat(firstUpdate.get("createdAt").asText()).isEqualTo(NOW.minusSeconds(90).toString());
        assertThat(detail.get("history").get(1).get("id").asText()).isEqualTo(laterId.toString());
        assertThat(detail.get("history").get(1).get("response").asText()).isEqualTo("Se solucionó");
        assertThat(body).doesNotContain("Comentario de otro residente", "respondedBy", "adminResponse");
        String emptyBody = mvc.perform(get(path, second, otherComplex)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(emptyBody).get("history").isEmpty()).isTrue();
        for (UUID hidden : List.of(foreign, otherComplex, UUID.randomUUID())) {
            mvc.perform(get(path, first, hidden).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("PQRS no encontrada"))
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store"));
        }
    }

    @Test
    void queryRequiresResidentMembershipAndJwtAndEmptyListIsOk() throws Exception {
        UUID resident = residentComplex("Empty").getId();
        assertThat(list(resident, "").size()).isZero();
        UUID admin = complexWithRole("Admin-Query", MembershipRole.ADMIN).getId();
        UUID guard = complexWithRole("Guard-Query", MembershipRole.GUARD).getId();
        UUID withoutMembership = complexes.save(new ResidentialComplex("NoMember", "Street", "Popayán", 10)).getId();
        for (UUID denied : List.of(admin, guard, withoutMembership)) {
            mvc.perform(get("/api/complexes/{complexId}/pqrs/mine", denied)
                    .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isForbidden());
            mvc.perform(get("/api/complexes/{complexId}/pqrs/mine?status=BAD", denied)
                    .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isForbidden());
            mvc.perform(get("/api/complexes/{complexId}/pqrs/{pqrsId}", denied, UUID.randomUUID())
                    .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/complexes/{complexId}/pqrs/mine", UUID.randomUUID())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isNotFound());
        mvc.perform(get("/api/complexes/{complexId}/pqrs/mine?status=BAD", UUID.randomUUID())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isNotFound());
        mvc.perform(get("/api/complexes/{complexId}/pqrs/mine", resident))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/complexes/{complexId}/pqrs/{pqrsId}", resident, UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    // ── Gestión administrativa (UG-xx) ───────────────────────────────────

    @Test
    void adminInboxListsEveryPqrsOfTheComplexOrderedByLastUpdate() throws Exception {
        ResidentialComplex complex = complexWithRole("Admin-Inbox", MembershipRole.ADMIN);
        UUID complexId = complex.getId();
        UUID otherComplex = complexes.save(
                new ResidentialComplex("Admin-Inbox-Other", "Street", "Popayán", 10)).getId();
        UUID author = UUID.fromString("11111111-1111-1111-1111-111111111111");
        when(identity.getUser(author)).thenReturn(new IdentityClient.UserDetails(
                author.toString(), "ana@test.co", "Ana", "Pérez", "300", true, NOW, NOW));

        UUID old = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        UUID tiedLow = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
        UUID tiedHigh = UUID.fromString("00000000-0000-0000-0000-0000000000a3");
        insertPqrsWithUpdate(old, complexId, author, PqrsStatus.SUBMITTED, PqrsType.PETITION,
                NOW.minusSeconds(7200), NOW.minusSeconds(7200), null, null, null, null);
        insertPqrsWithUpdate(tiedLow, complexId, author, PqrsStatus.IN_PROGRESS, PqrsType.CLAIM,
                NOW.minusSeconds(3600), NOW, null, null, null, null);
        insertPqrsWithUpdate(tiedHigh, complexId, author, PqrsStatus.RESOLVED, PqrsType.COMPLAINT,
                NOW.minusSeconds(3600), NOW, "Resuelto", USER, NOW, NOW);
        insertPqrsWithUpdate(UUID.randomUUID(), otherComplex, author, PqrsStatus.SUBMITTED,
                PqrsType.PETITION, NOW, NOW, null, null, null, null);

        JsonNode result = adminList(complexId, "");
        assertThat(result.size()).isEqualTo(3);
        assertThat(result.get(0).get("id").asText()).isEqualTo(tiedHigh.toString());
        assertThat(result.get(1).get("id").asText()).isEqualTo(tiedLow.toString());
        assertThat(result.get(2).get("id").asText()).isEqualTo(old.toString());

        JsonNode first = result.get(0);
        assertThat(first.size()).isEqualTo(12);
        assertThat(first.get("authorId").asText()).isEqualTo(author.toString());
        assertThat(first.get("authorName").asText()).isEqualTo("Ana Pérez");
        assertThat(first.get("description").asText()).isEqualTo("Detalle");
        assertThat(first.get("adminResponse").asText()).isEqualTo("Resuelto");
        assertThat(first.get("updatedAt").asText()).isEqualTo(NOW.toString());
        assertThat(first.get("resolvedAt").asText()).isEqualTo(NOW.toString());
        assertThat(result.get(1).get("adminResponse").isNull()).isTrue();
    }

    @Test
    void adminInboxFiltersByStatusAndTypeAndRejectsInvalidFilters() throws Exception {
        UUID complexId = complexWithRole("Admin-Filters", MembershipRole.ADMIN).getId();
        insertPqrs(UUID.randomUUID(), complexId, USER, PqrsStatus.SUBMITTED, PqrsType.PETITION, NOW);
        insertPqrs(UUID.randomUUID(), complexId, USER, PqrsStatus.IN_PROGRESS, PqrsType.CLAIM, NOW);
        insertPqrs(UUID.randomUUID(), complexId, USER, PqrsStatus.RESOLVED, PqrsType.CLAIM, NOW);

        assertThat(adminList(complexId, "").size()).isEqualTo(3);
        assertThat(adminList(complexId, "?status=IN_PROGRESS").size()).isEqualTo(1);
        assertThat(adminList(complexId, "?type=CLAIM").size()).isEqualTo(2);
        assertThat(adminList(complexId, "?status=RESOLVED&type=CLAIM").size()).isEqualTo(1);
        assertThat(adminList(complexId, "?status=REJECTED").size()).isZero();

        mvc.perform(get("/api/complexes/{complexId}/pqrs?status=BAD", complexId)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mvc.perform(get("/api/complexes/{complexId}/pqrs?type=BAD", complexId)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void adminInboxAndDetailRequireAdminRole() throws Exception {
        UUID admin = complexWithRole("Admin-Access", MembershipRole.ADMIN).getId();
        UUID resident = residentComplex("Resident-Access").getId();
        UUID guard = complexWithRole("Guard-Access", MembershipRole.GUARD).getId();
        UUID withoutMembership = complexes.save(
                new ResidentialComplex("NoMember-Admin", "Street", "Popayán", 10)).getId();
        for (UUID forbidden : List.of(resident, guard, withoutMembership)) {
            mvc.perform(get("/api/complexes/{complexId}/pqrs", forbidden)
                            .header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/complexes/{complexId}/pqrs/{pqrsId}/admin", forbidden, UUID.randomUUID())
                            .header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isForbidden());
            mvc.perform(updateRequest(forbidden, UUID.randomUUID(),
                            "{\"status\":\"IN_PROGRESS\",\"response\":\"Ok\"}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/complexes/{complexId}/pqrs", UUID.randomUUID())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/complexes/{complexId}/pqrs", admin))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/complexes/{complexId}/pqrs/{pqrsId}/admin", admin, UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminUpdatesStatusRecordsResponseAndTraceability() throws Exception {
        UUID complexId = complexWithRole("Admin-Update", MembershipRole.ADMIN).getId();
        UUID pqrsId = UUID.randomUUID();
        insertPqrs(pqrsId, complexId, USER, PqrsStatus.SUBMITTED, PqrsType.PETITION,
                NOW.minusSeconds(3600));
        when(identity.getUser(USER)).thenReturn(new IdentityClient.UserDetails(
                USER.toString(), "ana@test.co", "Ana", "Pérez", "300", true, NOW, NOW));

        JsonNode inProgress = updateStatus(complexId, pqrsId,
                "{\"status\":\"IN_PROGRESS\",\"response\":\"  Estamos revisando  \"}");
        assertThat(inProgress.get("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(inProgress.get("adminResponse").asText()).isEqualTo("Estamos revisando");
        assertThat(inProgress.get("respondedBy").asText()).isEqualTo(USER.toString());
        assertThat(inProgress.get("respondedByName").asText()).isEqualTo("Ana Pérez");
        assertThat(inProgress.get("respondedAt").asText()).isEqualTo(NOW.toString());
        assertThat(inProgress.get("updatedAt").asText()).isEqualTo(NOW.toString());
        assertThat(inProgress.get("resolvedAt").isNull()).isTrue();
        assertThat(inProgress.get("history").size()).isEqualTo(1);
        JsonNode entry = inProgress.get("history").get(0);
        assertThat(entry.get("fromStatus").asText()).isEqualTo("SUBMITTED");
        assertThat(entry.get("toStatus").asText()).isEqualTo("IN_PROGRESS");
        assertThat(entry.get("response").asText()).isEqualTo("Estamos revisando");
        assertThat(entry.get("respondedBy").asText()).isEqualTo(USER.toString());
        assertThat(entry.get("respondedByName").asText()).isEqualTo("Ana Pérez");
        assertThat(entry.get("createdAt").asText()).isEqualTo(NOW.toString());

        when(clock.instant()).thenReturn(NOW.plusSeconds(60));
        JsonNode resolved = updateStatus(complexId, pqrsId,
                "{\"status\":\"RESOLVED\",\"response\":\"Luminaria reparada\"}");
        assertThat(resolved.get("status").asText()).isEqualTo("RESOLVED");
        assertThat(resolved.get("resolvedAt").asText()).isEqualTo(NOW.plusSeconds(60).toString());
        assertThat(resolved.get("updatedAt").asText()).isEqualTo(NOW.plusSeconds(60).toString());
        assertThat(resolved.get("history").size()).isEqualTo(2);
        assertThat(resolved.get("history").get(0).get("toStatus").asText()).isEqualTo("IN_PROGRESS");
        assertThat(resolved.get("history").get(1).get("toStatus").asText()).isEqualTo("RESOLVED");

        mvc.perform(updateRequest(complexId, pqrsId,
                        "{\"status\":\"IN_PROGRESS\",\"response\":\"Reabrir\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("No se puede cambiar una PQRS de RESOLVED a IN_PROGRESS"));

        var stored = pqrs.findById(pqrsId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(PqrsStatus.RESOLVED);
        assertThat(stored.getAdminResponse()).isEqualTo("Luminaria reparada");
        assertThat(stored.getResolvedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(jdbc.queryForObject("select count(*) from pqrs_status_history", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void adminUpdateValidatesBodyAndRejectsInvalidTransitions() throws Exception {
        UUID complexId = complexWithRole("Admin-Validation", MembershipRole.ADMIN).getId();
        UUID pqrsId = UUID.randomUUID();
        insertPqrs(pqrsId, complexId, USER, PqrsStatus.SUBMITTED, PqrsType.PETITION, NOW);

        for (String invalid : List.of(
                "{}",
                "{\"status\":\"IN_PROGRESS\"}",
                "{\"status\":\"IN_PROGRESS\",\"response\":\"   \"}",
                "{\"status\":\"IN_PROGRESS\",\"response\":\"" + "a".repeat(2001) + "\"}",
                "{\"status\":\"UNKNOWN\",\"response\":\"Ok\"}",
                "{\"status\":\"IN_PROGRESS\",\"response\":\"Ok\",\"adminId\":\""
                        + UUID.randomUUID() + "\"}")) {
            mvc.perform(updateRequest(complexId, pqrsId, invalid))
                    .andExpect(status().isBadRequest());
        }

        mvc.perform(updateRequest(complexId, pqrsId,
                        "{\"status\":\"SUBMITTED\",\"response\":\"Ok\"}"))
                .andExpect(status().isConflict());

        UUID otherComplex = complexWithRole("Admin-Validation-Other", MembershipRole.ADMIN).getId();
        mvc.perform(updateRequest(otherComplex, pqrsId,
                        "{\"status\":\"IN_PROGRESS\",\"response\":\"Ok\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(updateRequest(complexId, UUID.randomUUID(),
                        "{\"status\":\"IN_PROGRESS\",\"response\":\"Ok\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/complexes/{complexId}/pqrs/{pqrsId}/status", complexId, pqrsId)
                        .contentType("application/json")
                        .content("{\"status\":\"IN_PROGRESS\",\"response\":\"Ok\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject("select count(*) from pqrs_status_history", Integer.class))
                .isZero();
        assertThat(pqrs.findById(pqrsId).orElseThrow().getStatus()).isEqualTo(PqrsStatus.SUBMITTED);
    }

    @Test
    void adminDetailReturnsFullTraceability() throws Exception {
        UUID complexId = complexWithRole("Admin-Detail", MembershipRole.ADMIN).getId();
        UUID pqrsId = UUID.randomUUID();
        insertPqrs(pqrsId, complexId, USER, PqrsStatus.SUBMITTED, PqrsType.COMPLAINT,
                NOW.minusSeconds(3600));
        updateStatus(complexId, pqrsId,
                "{\"status\":\"REJECTED\",\"response\":\"No corresponde al conjunto\"}");

        JsonNode detail = adminDetail(complexId, pqrsId);
        assertThat(detail.size()).isEqualTo(15);
        assertThat(detail.get("description").asText()).isEqualTo("Detalle");
        assertThat(detail.get("status").asText()).isEqualTo("REJECTED");
        assertThat(detail.get("adminResponse").asText()).isEqualTo("No corresponde al conjunto");
        assertThat(detail.get("respondedByName").asText()).isEqualTo("Administrador");
        assertThat(detail.get("resolvedAt").isNull()).isTrue();
        assertThat(detail.get("history").size()).isEqualTo(1);
        assertThat(detail.get("history").get(0).get("toStatus").asText()).isEqualTo("REJECTED");

        mvc.perform(get("/api/complexes/{complexId}/pqrs/{pqrsId}/admin", complexId, UUID.randomUUID())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("PQRS no encontrada"));
    }

    private JsonNode adminList(UUID complexId, String query) throws Exception {
        String response = mvc.perform(get("/api/complexes/{complexId}/pqrs" + query, complexId)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .isEqualTo("no-store"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response);
    }

    private JsonNode adminDetail(UUID complexId, UUID pqrsId) throws Exception {
        String response = mvc.perform(get("/api/complexes/{complexId}/pqrs/{pqrsId}/admin",
                                complexId, pqrsId)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .isEqualTo("no-store"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response);
    }

    private JsonNode updateStatus(UUID complexId, UUID pqrsId, String json) throws Exception {
        String response = mvc.perform(updateRequest(complexId, pqrsId, json))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .isEqualTo("no-store"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder updateRequest(
            UUID complexId, UUID pqrsId, String json) {
        return patch("/api/complexes/{complexId}/pqrs/{pqrsId}/status", complexId, pqrsId)
                .header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json").content(json);
    }

    private void insertPqrsWithUpdate(UUID id, UUID complexId, UUID authorId, PqrsStatus status,
            PqrsType type, Instant createdAt, Instant updatedAt, String adminResponse,
            UUID respondedBy, Instant respondedAt, Instant resolvedAt) {
        jdbc.update("insert into pqrs (id,complex_id,author_id,type,subject,description,status,"
                        + "created_at,updated_at,admin_response,responded_by,responded_at,resolved_at) "
                        + "values (?,?,?,?,?,?,?,?,?,?,?,?,?)", id, complexId, authorId, type.name(),
                "Asunto", "Detalle", status.name(), java.sql.Timestamp.from(createdAt),
                updatedAt == null ? null : java.sql.Timestamp.from(updatedAt), adminResponse,
                respondedBy, respondedAt == null ? null : java.sql.Timestamp.from(respondedAt),
                resolvedAt == null ? null : java.sql.Timestamp.from(resolvedAt));
    }

    private JsonNode list(UUID complexId, String query) throws Exception {
        String response = mvc.perform(get("/api/complexes/{complexId}/pqrs/mine" + query, complexId)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response);
    }

    private void insertPqrs(UUID id, UUID complexId, UUID authorId, PqrsStatus status, PqrsType type, Instant createdAt) {
        jdbc.update("insert into pqrs (id,complex_id,author_id,type,subject,description,status,created_at) "
                        + "values (?,?,?,?,?,?,?,?)", id, complexId, authorId, type.name(), "Asunto", "Detalle",
                status.name(), java.sql.Timestamp.from(createdAt));
    }

    private Object[] row(UUID id, UUID complexId, String type, String subject, String description, String status) {
        return new Object[] {id, complexId, USER, type, subject, description, status, java.sql.Timestamp.from(NOW)};
    }

    private ResidentialComplex residentComplex(String name) {
        return complexWithRole(name, MembershipRole.RESIDENT);
    }

    private ResidentialComplex complexWithRole(String name, MembershipRole role) {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(name, "Street", "Popayán", 10));
        memberships.save(new Membership(USER, complex, role, role == MembershipRole.RESIDENT ? "1" : null));
        return complex;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(
            UUID complexId, String key, String json) {
        var builder = post("/api/complexes/{complexId}/pqrs", complexId)
                .header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json").content(json);
        if (key != null) builder.header("Idempotency-Key", key);
        return builder;
    }

    private JsonNode create(UUID complexId, String key, String json) throws Exception {
        String response = mvc.perform(request(complexId, key, json))
                .andExpect(status().isCreated())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(response);
    }

    private String body(String type, String subject, String description) {
        return "{\"type\":" + json(type) + ",\"subject\":" + json(subject)
                + ",\"description\":" + json(description) + "}";
    }

    private String json(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }
}
