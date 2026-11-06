package co.edu.unicauca.security_service;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.entity.Checkpoint;
import co.edu.unicauca.security_service.entity.CheckpointTagAssignment;
import co.edu.unicauca.security_service.entity.PatrolRoute;
import co.edu.unicauca.security_service.entity.RouteCheckpoint;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.repository.CheckpointTagRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.repository.RouteCheckpointRepository;
import co.edu.unicauca.security_service.service.PatrolExecutionStore;
import java.time.Clock;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PatrolExecutionPostgresTests {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @Container static final GenericContainer<?> RABBIT = new GenericContainer<>(DockerImageName.parse("rabbitmq:4-alpine"))
            .withExposedPorts(5672).withEnv("RABBITMQ_DEFAULT_USER", "test-user")
            .withEnv("RABBITMQ_DEFAULT_PASS", "test-password");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("SECURITY_DB_URL", POSTGRES::getJdbcUrl);
        registry.add("SECURITY_DB_USER", POSTGRES::getUsername);
        registry.add("SECURITY_DB_PASSWORD", POSTGRES::getPassword);
        registry.add("AUTH0_ISSUER_URI", () -> "https://issuer.test/");
        registry.add("AUTH0_AUDIENCE", () -> "urbanguard-test");
        registry.add("RABBITMQ_HOST", RABBIT::getHost);
        registry.add("RABBITMQ_PORT", () -> RABBIT.getMappedPort(5672));
        registry.add("RABBITMQ_USERNAME", () -> "test-user");
        registry.add("RABBITMQ_PASSWORD", () -> "test-password");
    }

    private static final String TOKEN = "patrol-test-token";
    private static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0000-000000000201");
    private static final UUID GUARD = UUID.fromString("00000000-0000-0000-0000-000000000202");
    private static final UUID OTHER_GUARD = UUID.fromString("00000000-0000-0000-0000-000000000203");
    private static final AtomicInteger UID_SEQUENCE = new AtomicInteger(0x12340000);
    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean CommunityAuthorizationClient authorization;
    @MockitoBean Clock clock;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CheckpointRepository checkpoints;
    @Autowired CheckpointTagRepository tags;
    @Autowired PatrolRouteRepository routes;
    @Autowired RouteCheckpointRepository links;
    @Autowired PatrolExecutionStore executionStore;
    @Autowired PlatformTransactionManager transactions;
    private final AtomicReference<Instant> current = new AtomicReference<>();

    @BeforeEach void setUp() {
        jdbc.update("delete from scan_idempotency_records");
        jdbc.update("delete from checkpoint_scans");
        jdbc.update("delete from guard_active_claims");
        jdbc.update("delete from patrol_executions");
        jdbc.update("delete from occurrence_checkpoints");
        jdbc.update("delete from patrol_occurrences");
        time("2026-10-19T14:00:00Z");
        when(clock.instant()).thenAnswer(invocation -> current.get());
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "none").claim("sub", "patrol-test").build());
    }
    private void time(String iso) { current.set(Instant.parse(iso)); }
    private void authorized(UUID complex, UUID guard) {
        when(authorization.requireAdmin(complex, "Bearer " + TOKEN)).thenReturn(ADMIN);
        when(authorization.requireGuard(complex, "Bearer " + TOKEN)).thenReturn(guard);
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder secured(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.tokenValue(TOKEN))).header("Authorization", "Bearer " + TOKEN);
    }
    private String root(UUID complex) { return "/api/complexes/" + complex; }
    private record Fixture(UUID route, List<UUID> points, List<String> uids) {}
    private Fixture route(UUID complex, String name, int count) {
        List<UUID> ids = new java.util.ArrayList<>();
        List<String> uids = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            Checkpoint point = checkpoints.saveAndFlush(new Checkpoint(complex, name + " " + i,
                    null, null, ADMIN, current.get()));
            String uid = "%08X".formatted(UID_SEQUENCE.incrementAndGet());
            tags.saveAndFlush(new CheckpointTagAssignment(point, uid, ADMIN, current.get()));
            ids.add(point.id); uids.add(uid);
        }
        PatrolRoute route = routes.saveAndFlush(new PatrolRoute(complex, name, null, ADMIN, current.get()));
        for (int i = 0; i < ids.size(); i++)
            links.saveAndFlush(new RouteCheckpoint(route.id, ids.get(i), complex, i + 1));
        return new Fixture(route.id, ids, uids);
    }
    private String batch(String... entries) {
        return "{\"weekStartDate\":\"2026-10-19\",\"occurrences\":[" + String.join(",", entries) + "]}";
    }
    private String entry(UUID route, String at) {
        return "{\"routeId\":\"" + route + "\",\"scheduledAt\":\"" + at + "\"}";
    }
    private UUID occurrence(UUID complex, String at) {
        return jdbc.queryForObject("select id from patrol_occurrences where complex_id=? and scheduled_at=?::timestamptz order by id limit 1",
                UUID.class, complex, at);
    }
    private UUID execution(UUID occurrence) {
        return jdbc.queryForObject("select id from patrol_executions where occurrence_id=?", UUID.class, occurrence);
    }
    private void create(UUID complex, String body) throws Exception {
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/batches"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
    }
    private void awaitCheckpointLockWait() throws InterruptedException {
        long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < until) {
            Integer waiting = jdbc.queryForObject("select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock' and query ilike '%checkpoints%'",
                    Integer.class);
            if (waiting != null && waiting > 0) return;
            Thread.sleep(25);
        }
        throw new AssertionError("La operación no esperó el lock PostgreSQL de checkpoints");
    }

    @Test void weeklyBatchDeadlineFallbackSnapshotAndAdminGuardLists() throws Exception {
        UUID complex = UUID.randomUUID(), foreign = UUID.randomUUID();
        authorized(complex, GUARD);
        Fixture a = route(complex, "A", 2), b = route(complex, "B", 1);
        Fixture other = route(foreign, "Other", 1);
        create(complex, batch(entry(a.route(), "2026-10-19T16:00:00-05:00"),
                entry(b.route(), "2026-10-19T20:00:00-05:00")));
        create(complex, batch(entry(a.route(), "2026-10-19T16:00:00-05:00"),
                entry(b.route(), "2026-10-19T20:00:00-05:00")));
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where complex_id=?",
                Integer.class, complex)).isEqualTo(2);
        UUID first = occurrence(complex, "2026-10-19T16:00:00-05:00");
        assertThat(jdbc.queryForObject("select deadline_at from patrol_occurrences where id=?", Timestamp.class, first).toInstant())
                .isEqualTo(Instant.parse("2026-10-20T01:00:00Z"));
        assertThat(jdbc.queryForObject("select count(*) from occurrence_checkpoints where occurrence_id=?",
                Integer.class, first)).isEqualTo(2);
        mvc.perform(secured(get(root(complex) + "/patrol-occurrences?from=2026-10-19&to=2026-10-19")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].routeName").value("A"))
                .andExpect(jsonPath("$[0].pointsExpected").value(2))
                .andExpect(jsonPath("$[0].available").value(false))
                .andExpect(jsonPath("$[1].deadlineAt").value("2026-10-20T04:00:00Z"));
        mvc.perform(secured(get(root(complex) + "/patrol-occurrences/available?from=2026-10-19&to=2026-10-19")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/batches"))
                .contentType(MediaType.APPLICATION_JSON).content(batch(entry(other.route(), "2026-10-19T17:00:00-05:00"))))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where complex_id=?",
                Integer.class, complex)).isEqualTo(2);
    }

    @Test void routeScheduleBatchIsIdempotentAndReconcilesFutureOccurrences() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Reconcile", 1);
        String firstEntry = entry(route.route(), "2026-10-19T16:00:00-05:00");
        String firstBatch = "{\"weekStartDate\":\"2026-10-19\",\"routeIds\":[\"" + route.route()
                + "\"],\"occurrences\":[" + firstEntry + "]}";
        create(complex, firstBatch);
        create(complex, firstBatch);
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where route_id=?",
                Integer.class, route.route())).isEqualTo(1);
        UUID occurrence = occurrence(complex, "2026-10-19T16:00:00-05:00");

        Checkpoint replacementPoint = checkpoints.saveAndFlush(new Checkpoint(
                complex, "Replacement", null, null, ADMIN, current.get()));
        String updateBody = "{\"name\":\"Reconciled route\",\"active\":true,\"checkpointIds\":[\""
                + replacementPoint.id + "\"]}";
        mvc.perform(secured(put(root(complex) + "/patrol-routes/" + route.route())
                .contentType(MediaType.APPLICATION_JSON).content(updateBody)))
                .andExpect(status().isOk());
        create(complex, firstBatch);
        assertThat(jdbc.queryForObject(
                "select checkpoint_id from occurrence_checkpoints where occurrence_id=?",
                UUID.class, occurrence)).isEqualTo(replacementPoint.id);
        assertThat(jdbc.queryForObject(
                "select route_name_snapshot from patrol_occurrences where id=?",
                String.class, occurrence)).isEqualTo("Reconciled route");

        String replacement = "{\"weekStartDate\":\"2026-10-19\",\"routeIds\":[\"" + route.route()
                + "\"],\"occurrences\":[" + entry(route.route(), "2026-10-19T18:00:00-05:00") + "]}";
        create(complex, replacement);
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where route_id=?",
                Integer.class, route.route())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select scheduled_at from patrol_occurrences where route_id=?",
                Timestamp.class, route.route()).toInstant())
                .isEqualTo(Instant.parse("2026-10-19T23:00:00Z"));

        String cancel = "{\"weekStartDate\":\"2026-10-19\",\"routeIds\":[\"" + route.route()
                + "\"],\"occurrences\":[]}";
        create(complex, cancel);
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where route_id=?",
                Integer.class, route.route())).isZero();
    }

    @Test void recomputesUnfrozenButRejectsWholeBatchAfterFreezeAndInvalidBodies() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture a = route(complex, "A", 1), b = route(complex, "B", 1), c = route(complex, "C", 1);
        create(complex, batch(entry(a.route(), "2026-10-19T16:00:00-05:00"),
                entry(b.route(), "2026-10-19T20:00:00-05:00")));
        create(complex, batch(entry(c.route(), "2026-10-19T18:00:00-05:00")));
        UUID first = occurrence(complex, "2026-10-19T16:00:00-05:00");
        assertThat(jdbc.queryForObject("select deadline_at from patrol_occurrences where id=?", Timestamp.class, first).toInstant())
                .isEqualTo(Instant.parse("2026-10-19T23:00:00Z"));
        time("2026-10-19T21:00:00Z"); // 16:00 Bogota: A is frozen.
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/batches"))
                .contentType(MediaType.APPLICATION_JSON).content(batch(entry(c.route(), "2026-10-19T17:00:00-05:00"),
                        entry(c.route(), "2026-10-19T19:00:00-05:00"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where complex_id=?",
                Integer.class, complex)).isEqualTo(3);
        for (String bad : List.of("{}", batch(entry(a.route(), "2026-10-19T16:00:00Z")),
                "{\"weekStartDate\":\"2026-10-20\",\"occurrences\":["
                        + entry(a.route(), "2026-10-20T16:00:00-05:00") + "]}",
                "{\"weekStartDate\":\"2026-10-19\",\"occurrences\":[],\"extra\":1}")) {
            mvc.perform(secured(post(root(complex) + "/patrol-occurrences/batches"))
                    .contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
        }
    }

    @Test void startScansOrderReplacementIdempotencyAndCompletion() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Perimeter", 2);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00"),
                entry(route.route(), "2026-10-19T12:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        String start = root(complex) + "/patrol-occurrences/" + occurrence + "/start";
        mvc.perform(secured(post(start))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TOO_EARLY"));
        time("2026-10-19T14:50:00Z");
        mvc.perform(secured(post(start))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.pointsExpected").value(2));
        UUID execution = execution(occurrence);
        String scans = root(complex) + "/patrol-executions/" + execution + "/scans";
        mvc.perform(secured(post(scans)).header("Idempotency-Key", "wrong-order")
                .contentType(MediaType.APPLICATION_JSON).content("{\"uid\":\"" + route.uids().get(1) + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHECKPOINT_OUT_OF_ORDER"))
                .andExpect(jsonPath("$.details.expectedCheckpoint.position").value(1));
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_scans where execution_id=?",
                Integer.class, execution)).isZero();
        mvc.perform(secured(post(scans)).header("Idempotency-Key", "first-scan")
                .contentType(MediaType.APPLICATION_JSON).content("{\"uid\":\"" + route.uids().getFirst() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pointsCompleted").value(1));
        jdbc.update("update checkpoints set active=false where id=?", route.points().get(1));
        jdbc.update("update checkpoint_tag_assignments set unassigned_at=?::timestamptz,unassigned_by=? where checkpoint_id=? and unassigned_at is null",
                "2026-10-19T14:51:00Z", ADMIN, route.points().get(1));
        String newUid = "%08X".formatted(UID_SEQUENCE.incrementAndGet());
        Checkpoint point = checkpoints.findById(route.points().get(1)).orElseThrow();
        tags.saveAndFlush(new CheckpointTagAssignment(point, newUid, ADMIN, Instant.parse("2026-10-19T14:51:00Z")));
        time("2026-10-19T14:52:00Z");
        mvc.perform(secured(post(scans)).header("Idempotency-Key", "second-scan")
                .contentType(MediaType.APPLICATION_JSON).content("{\"uid\":\"" + newUid + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.pointsCompleted").value(2));
        mvc.perform(secured(post(scans)).header("Idempotency-Key", "second-scan")
                .contentType(MediaType.APPLICATION_JSON).content("{\"uid\":\"" + newUid + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(secured(post(scans)).header("Idempotency-Key", "second-scan")
                .contentType(MediaType.APPLICATION_JSON).content("{\"uid\":\"FFFFFFFF\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_scans where execution_id=?",
                Integer.class, execution)).isEqualTo(2);
        mvc.perform(secured(get(root(complex) + "/patrol-executions/" + execution)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.completedAt").exists());
        mvc.perform(secured(get(root(complex) + "/patrol-executions/mine")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].routeName").value("Perimeter"))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"));
        mvc.perform(secured(delete(root(complex) + "/patrol-routes/" + route.route())))
                .andExpect(status().isNoContent());
        assertThat(routes.findById(route.route()).orElseThrow().active).isFalse();
        assertThat(routes.findById(route.route()).orElseThrow().archived).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where route_id=?",
                Integer.class, route.route())).isEqualTo(1);
        mvc.perform(secured(get(root(complex) + "/patrol-executions/mine")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(secured(get(root(complex) + "/patrol-executions/active"))).andExpect(status().isNoContent());
    }

    @Test void inactiveBeforeStartAndOwnerTenantAndExpiredOutcomes() throws Exception {
        UUID complex = UUID.randomUUID(), foreign = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Inactive", 1);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        jdbc.update("update checkpoints set active=false where id=?", route.points().getFirst());
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/" + occurrence + "/start")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTE_HAS_INACTIVE_CHECKPOINTS"))
                .andExpect(jsonPath("$.details[0].checkpointId").value(route.points().getFirst().toString()));
        assertThat(jdbc.queryForObject("select count(*) from patrol_executions where occurrence_id=?",
                Integer.class, occurrence)).isZero();
        jdbc.update("update checkpoints set active=true where id=?", route.points().getFirst());
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/" + occurrence + "/start")))
                .andExpect(status().isCreated());
        UUID execution = execution(occurrence);
        when(authorization.requireGuard(complex, "Bearer " + TOKEN)).thenReturn(OTHER_GUARD);
        mvc.perform(secured(get(root(complex) + "/patrol-executions/" + execution))).andExpect(status().isNotFound());
        authorized(foreign, OTHER_GUARD);
        mvc.perform(secured(get(root(foreign) + "/patrol-executions/" + execution))).andExpect(status().isNotFound());
        when(authorization.requireGuard(complex, "Bearer " + TOKEN)).thenReturn(GUARD);
        time("2026-10-19T18:00:00Z"); // 13:00 Bogota, exclusive fallback deadline.
        mvc.perform(secured(get(root(complex) + "/patrol-executions/" + execution)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INCOMPLETE"));
        mvc.perform(secured(get(root(complex) + "/patrol-occurrences/available")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(secured(get(root(complex) + "/patrol-occurrences/available?from=2026-10-19&to=2026-10-19")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("INCOMPLETE"))
                .andExpect(jsonPath("$[0].available").value(false));
        mvc.perform(secured(post(root(complex) + "/patrol-executions/" + execution + "/scans"))
                .header("Idempotency-Key", "late").contentType(MediaType.APPLICATION_JSON)
                .content("{\"uid\":\"" + route.uids().getFirst() + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXECUTION_INCOMPLETE"));
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_scans where execution_id=?",
                Integer.class, execution)).isZero();
    }

    @Test void onlyFirstGuardCanStartAndOneGuardCannotRunTwoOccurrences() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture first = route(complex, "First", 1), second = route(complex, "Second", 1);
        create(complex, batch(entry(first.route(), "2026-10-19T10:00:00-05:00"),
                entry(second.route(), "2026-10-19T10:00:00-05:00")));
        UUID firstOccurrence = jdbc.queryForObject("select id from patrol_occurrences where route_id=?", UUID.class, first.route());
        UUID secondOccurrence = jdbc.queryForObject("select id from patrol_occurrences where route_id=?", UUID.class, second.route());
        time("2026-10-19T14:50:00Z");
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/" + firstOccurrence + "/start")))
                .andExpect(status().isCreated());
        mvc.perform(secured(get(root(complex) + "/patrol-executions/active")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.occurrenceId").value(firstOccurrence.toString()));
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/" + secondOccurrence + "/start")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GUARD_ALREADY_HAS_ACTIVE_EXECUTION"));
        when(authorization.requireGuard(complex, "Bearer " + TOKEN)).thenReturn(OTHER_GUARD);
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/" + firstOccurrence + "/start")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OCCURRENCE_ALREADY_STARTED"));
        mvc.perform(secured(get(root(complex) + "/patrol-executions/active"))).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from patrol_executions where complex_id=?", Integer.class, complex))
                .isEqualTo(1);
    }

    @Test void rejectedScansAreIdempotentAndDoNotAdvanceRoute() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Scans", 2);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/" + occurrence + "/start")))
                .andExpect(status().isCreated());
        UUID execution = execution(occurrence);
        String scans = root(complex) + "/patrol-executions/" + execution + "/scans";
        String unknown = "{\"uid\":\"FFFFFFFF\"}";
        for (int i = 0; i < 2; i++)
            mvc.perform(secured(post(scans)).header("Idempotency-Key", "unknown")
                    .contentType(MediaType.APPLICATION_JSON).content(unknown))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("UNKNOWN_NFC_TAG"));
        mvc.perform(secured(post(scans)).header("Idempotency-Key", "unknown")
                .contentType(MediaType.APPLICATION_JSON).content("{\"uid\":\"" + route.uids().getFirst() + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        mvc.perform(secured(post(scans)).contentType(MediaType.APPLICATION_JSON).content(unknown))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
        mvc.perform(secured(post(scans)).header("Idempotency-Key", "outside-route")
                .contentType(MediaType.APPLICATION_JSON).content("{\"uid\":\"" + route.uids().get(1) + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CHECKPOINT_OUT_OF_ORDER"));
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_scans where execution_id=?", Integer.class, execution))
                .isZero();
        assertThat(jdbc.queryForObject("select count(*) from scan_idempotency_records where execution_id=?", Integer.class, execution))
                .isEqualTo(2);
    }

    @Test void simultaneousStartsAndIdempotentScansHaveOneDatabaseWinner() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Concurrent", 1);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch go = new CountDownLatch(1);
            var first = pool.submit(() -> { go.await(); return executionStore.start(complex, occurrence, GUARD); });
            var second = pool.submit(() -> { go.await(); return executionStore.start(complex, occurrence, OTHER_GUARD); });
            go.countDown();
            int successes = 0;
            for (var future : List.of(first, second)) {
                try { future.get(); successes++; }
                catch (java.util.concurrent.ExecutionException ex) {
                    assertThat(ex.getCause()).isInstanceOf(co.edu.unicauca.security_service.exception.PatrolApiException.class);
                }
            }
            assertThat(successes).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from patrol_executions where occurrence_id=?", Integer.class, occurrence))
                    .isEqualTo(1);
            UUID winner = jdbc.queryForObject("select guard_id from patrol_executions where occurrence_id=?", UUID.class, occurrence);
            UUID execution = execution(occurrence);
            CountDownLatch scanGo = new CountDownLatch(1);
            var scanA = pool.submit(() -> { scanGo.await(); return executionStore.scan(complex, execution, winner,
                    route.uids().getFirst(), "same-scan"); });
            var scanB = pool.submit(() -> { scanGo.await(); return executionStore.scan(complex, execution, winner,
                    route.uids().getFirst(), "same-scan"); });
            scanGo.countDown();
            assertThat(scanA.get().json()).isEqualTo(scanB.get().json());
            assertThat(jdbc.queryForObject("select count(*) from checkpoint_scans where execution_id=?", Integer.class, execution))
                    .isEqualTo(1);
        }
    }

    @Test void batchRechecksClockAfterPreparingSnapshotBeforeChangingFrozenDeadline() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture first = route(complex, "Freeze boundary A", 1);
        Fixture second = route(complex, "Freeze boundary B", 1);
        create(complex, batch(entry(first.route(), "2026-10-19T16:00:00-05:00")));
        AtomicInteger clockReads = new AtomicInteger();
        when(clock.instant()).thenAnswer(invocation -> clockReads.incrementAndGet() == 1
                ? Instant.parse("2026-10-19T20:49:59Z")
                : Instant.parse("2026-10-19T20:50:00Z"));
        mvc.perform(secured(post(root(complex) + "/patrol-occurrences/batches"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(batch(entry(second.route(), "2026-10-19T18:00:00-05:00"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where complex_id=?", Integer.class, complex))
                .isEqualTo(1);
        assertThat(clockReads.get()).isGreaterThanOrEqualTo(2);
    }

    @Test void simultaneousStartsForSameGuardAcrossOccurrencesKeepOnlyOneClaim() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture a = route(complex, "Guard A", 1), b = route(complex, "Guard B", 1);
        create(complex, batch(entry(a.route(), "2026-10-19T10:00:00-05:00"),
                entry(b.route(), "2026-10-19T10:00:00-05:00")));
        UUID first = jdbc.queryForObject("select id from patrol_occurrences where route_id=?", UUID.class, a.route());
        UUID second = jdbc.queryForObject("select id from patrol_occurrences where route_id=?", UUID.class, b.route());
        time("2026-10-19T14:50:00Z");
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch go = new CountDownLatch(1);
            var attemptA = pool.submit(() -> { go.await(); return executionStore.start(complex, first, GUARD); });
            var attemptB = pool.submit(() -> { go.await(); return executionStore.start(complex, second, GUARD); });
            go.countDown();
            int successes = 0;
            for (var future : List.of(attemptA, attemptB)) {
                try { future.get(); successes++; }
                catch (java.util.concurrent.ExecutionException ex) {
                    assertThat(ex.getCause()).isInstanceOf(co.edu.unicauca.security_service.exception.PatrolApiException.class);
                }
            }
            assertThat(successes).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from patrol_executions where guard_id=?", Integer.class, GUARD))
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from guard_active_claims where guard_id=?", Integer.class, GUARD))
                    .isEqualTo(1);
        }
    }

    @Test void startBlockedByCheckpointLockRechecksDeadlineAfterWait() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Lock deadline", 1);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch locked = new CountDownLatch(1), release = new CountDownLatch(1);
            var blocker = pool.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                jdbc.queryForObject("select active from checkpoints where id=? for update", Boolean.class,
                        route.points().getFirst());
                locked.countDown();
                try { release.await(); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                return null;
            }));
            assertThat(locked.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var attempt = pool.submit(() -> executionStore.start(complex, occurrence, GUARD));
            try {
                awaitCheckpointLockWait();
                time("2026-10-19T18:00:00Z");
            } finally { release.countDown(); }
            blocker.get();
            org.assertj.core.api.Assertions.assertThatThrownBy(attempt::get)
                    .hasCauseInstanceOf(co.edu.unicauca.security_service.exception.PatrolApiException.class)
                    .satisfies(ex -> assertThat(((co.edu.unicauca.security_service.exception.PatrolApiException)
                            ex.getCause()).code()).isEqualTo("OCCURRENCE_EXPIRED"));
            assertThat(jdbc.queryForObject("select count(*) from patrol_executions where occurrence_id=?", Integer.class, occurrence))
                    .isZero();
        }
    }

    @Test void concurrentAdminBatchesSerializeDeadlineRecalculation() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture a = route(complex, "Calendar A", 1), b = route(complex, "Calendar B", 1),
                c = route(complex, "Calendar C", 1);
        create(complex, batch(entry(a.route(), "2026-10-19T16:00:00-05:00")));
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch go = new CountDownLatch(1);
            var batchB = pool.submit(() -> {
                go.await(); create(complex, batch(entry(b.route(), "2026-10-19T18:00:00-05:00"))); return true;
            });
            var batchC = pool.submit(() -> {
                go.await(); create(complex, batch(entry(c.route(), "2026-10-19T20:00:00-05:00"))); return true;
            });
            go.countDown();
            assertThat(batchB.get()).isTrue();
            assertThat(batchC.get()).isTrue();
        }
        assertThat(jdbc.queryForObject("select count(*) from patrol_occurrences where complex_id=?", Integer.class, complex))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject("select deadline_at from patrol_occurrences where route_id=?", Timestamp.class,
                a.route()).toInstant()).isEqualTo(Instant.parse("2026-10-19T23:00:00Z"));
        assertThat(jdbc.queryForObject("select deadline_at from patrol_occurrences where route_id=?", Timestamp.class,
                b.route()).toInstant()).isEqualTo(Instant.parse("2026-10-20T01:00:00Z"));
    }

    @Test void checkpointDisabledWhileStartWaitsIsRejected() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Disable race", 1);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch locked = new CountDownLatch(1), release = new CountDownLatch(1);
            var blocker = pool.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                jdbc.queryForObject("select active from checkpoints where id=? for update", Boolean.class,
                        route.points().getFirst());
                locked.countDown();
                try { release.await(); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                jdbc.update("update checkpoints set active=false where id=?", route.points().getFirst());
                return null;
            }));
            assertThat(locked.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var attempt = pool.submit(() -> executionStore.start(complex, occurrence, GUARD));
            try { awaitCheckpointLockWait(); } finally { release.countDown(); }
            blocker.get();
            org.assertj.core.api.Assertions.assertThatThrownBy(attempt::get)
                    .hasCauseInstanceOf(co.edu.unicauca.security_service.exception.PatrolApiException.class)
                    .satisfies(ex -> assertThat(((co.edu.unicauca.security_service.exception.PatrolApiException)
                            ex.getCause()).code()).isEqualTo("ROUTE_HAS_INACTIVE_CHECKPOINTS"));
            assertThat(jdbc.queryForObject("select count(*) from patrol_executions where occurrence_id=?", Integer.class, occurrence))
                    .isZero();
        }
    }

    @Test void retiredTagCannotBeAcceptedWhileScanWaitsForReplacement() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Tag race", 1);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        executionStore.start(complex, occurrence, GUARD);
        UUID execution = execution(occurrence);
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch locked = new CountDownLatch(1), release = new CountDownLatch(1);
            var blocker = pool.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                jdbc.queryForObject("select active from checkpoints where id=? for update", Boolean.class,
                        route.points().getFirst());
                locked.countDown();
                try { release.await(); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                jdbc.update("update checkpoint_tag_assignments set unassigned_at=?::timestamptz, unassigned_by=? where checkpoint_id=? and unassigned_at is null",
                        "2026-10-19T14:51:00Z", ADMIN, route.points().getFirst());
                jdbc.update("insert into checkpoint_tag_assignments(id,checkpoint_id,normalized_uid,assigned_at,assigned_by) values (?,?,?,?::timestamptz,?)",
                        UUID.randomUUID(), route.points().getFirst(), "%08X".formatted(UID_SEQUENCE.incrementAndGet()),
                        "2026-10-19T14:51:00Z", ADMIN);
                return null;
            }));
            assertThat(locked.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var attempt = pool.submit(() -> executionStore.scan(complex, execution, GUARD,
                    route.uids().getFirst(), "replacement-race"));
            try { awaitCheckpointLockWait(); } finally { release.countDown(); }
            blocker.get();
            assertThat(attempt.get().status()).isEqualTo(404);
            assertThat(attempt.get().json()).contains("UNKNOWN_NFC_TAG");
            assertThat(jdbc.queryForObject("select count(*) from checkpoint_scans where execution_id=?", Integer.class, execution))
                    .isZero();
        }
    }

    @Test void finishClosesExecutionWithPointsMissingWhenIncomplete() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Finish Incomplete", 2);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        executionStore.start(complex, occurrence, GUARD);
        UUID execution = execution(occurrence);

        // Scan only first point
        mvc.perform(secured(post("/api/complexes/{complexId}/patrol-executions/{executionId}/scans", complex, execution))
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"uid\":\"" + route.uids().getFirst() + "\"}"))
                .andExpect(status().isOk());

        // Call finish
        mvc.perform(secured(post("/api/complexes/{complexId}/patrol-executions/{executionId}/finish", complex, execution)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INCOMPLETE"))
                .andExpect(jsonPath("$.completionReason").value("POINTS_MISSING"))
                .andExpect(jsonPath("$.serverTime").isNotEmpty());

        // Check database
        assertThat(jdbc.queryForObject("select completion_reason from patrol_executions where id=?", String.class, execution))
                .isEqualTo("POINTS_MISSING");
        // Claim released
        assertThat(jdbc.queryForObject("select count(*) from guard_active_claims where guard_id=?", Integer.class, GUARD))
                .isZero();

        // Idempotency: calling finish again returns same result
        mvc.perform(secured(post("/api/complexes/{complexId}/patrol-executions/{executionId}/finish", complex, execution)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INCOMPLETE"))
                .andExpect(jsonPath("$.completionReason").value("POINTS_MISSING"));
    }

    @Test void finishClosesExecutionWithCompletedWhenAllPointsScanned() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Finish Completed", 1);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        executionStore.start(complex, occurrence, GUARD);
        UUID execution = execution(occurrence);

        // Test with all points scanned first:
        mvc.perform(secured(post("/api/complexes/{complexId}/patrol-executions/{executionId}/scans", complex, execution))
                .header("Idempotency-Key", "key-all")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"uid\":\"" + route.uids().getFirst() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.completionReason").value("COMPLETED"));

        // Idempotent finish call on already completed execution
        mvc.perform(secured(post("/api/complexes/{complexId}/patrol-executions/{executionId}/finish", complex, execution)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.completionReason").value("COMPLETED"));
    }

    @Test void finishRejectsExpiredExecution() throws Exception {
        UUID complex = UUID.randomUUID(); authorized(complex, GUARD);
        Fixture route = route(complex, "Finish Expired", 1);
        create(complex, batch(entry(route.route(), "2026-10-19T10:00:00-05:00")));
        UUID occurrence = occurrence(complex, "2026-10-19T10:00:00-05:00");
        time("2026-10-19T14:50:00Z");
        executionStore.start(complex, occurrence, GUARD);
        UUID execution = execution(occurrence);

        // Advance time past deadline
        time("2026-10-19T19:00:00Z");
        mvc.perform(secured(post("/api/complexes/{complexId}/patrol-executions/{executionId}/finish", complex, execution)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OCCURRENCE_EXPIRED"));
    }
}
