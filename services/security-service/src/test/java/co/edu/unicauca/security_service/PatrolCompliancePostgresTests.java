package co.edu.unicauca.security_service;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.entity.Checkpoint;
import co.edu.unicauca.security_service.entity.CheckpointTagAssignment;
import co.edu.unicauca.security_service.entity.PatrolRoute;
import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.repository.CheckpointTagRepository;
import co.edu.unicauca.security_service.repository.PatrolComplianceRepository;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.service.PatrolComplianceService;
import co.edu.unicauca.security_service.service.PatrolTimeoutNotifier;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PatrolCompliancePostgresTests {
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

    private static final String TOKEN = "compliance-test-token";
    private static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0000-000000000301");
    private static final UUID GUARD = UUID.fromString("00000000-0000-0000-0000-000000000302");
    private static final AtomicInteger UID = new AtomicInteger(0x50000000);
    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean CommunityAuthorizationClient authorization;
    @MockitoBean Clock clock;
    @MockitoSpyBean PatrolComplianceRepository complianceRepository;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CheckpointRepository checkpoints;
    @Autowired CheckpointTagRepository tags;
    @Autowired PatrolEventOutboxJpaRepository eventOutbox;
    @Autowired PatrolRouteRepository routes;
    @Autowired PatrolComplianceService complianceService;
    @Autowired PatrolTimeoutNotifier timeoutNotifier;
    @Autowired PlatformTransactionManager transactions;
    private final AtomicReference<Instant> current = new AtomicReference<>();
    private final AtomicInteger clockReads = new AtomicInteger();

    @BeforeEach void setUp() {
        jdbc.update("delete from patrol_compliance_notifications");
        jdbc.update("delete from patrol_event_outbox");
        jdbc.update("delete from scan_idempotency_records");
        jdbc.update("delete from checkpoint_scans");
        jdbc.update("delete from guard_active_claims");
        jdbc.update("delete from patrol_executions");
        jdbc.update("delete from occurrence_checkpoints");
        jdbc.update("delete from patrol_occurrences");
        jdbc.update("delete from patrol_guards_snapshot where guard_id = ?", GUARD);
        current.set(Instant.parse("2026-10-20T15:00:00Z"));
        clockReads.set(0);
        when(clock.instant()).thenAnswer(invocation -> {
            clockReads.incrementAndGet();
            return current.get();
        });
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "none").claim("sub", "compliance-test").build());
    }

    private void allow(UUID complex) {
        when(authorization.requireAdmin(complex, "Bearer " + TOKEN)).thenReturn(ADMIN);
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder secured(String path) {
        return get(path).with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN);
    }
    private String base(UUID complex) { return "/api/complexes/" + complex + "/patrol-compliance"; }
    private static Timestamp at(String value) { return Timestamp.from(Instant.parse(value)); }

    private record Fixture(UUID occurrence, UUID route, List<UUID> points, List<UUID> assignments) {}
    private Fixture occurrence(UUID complex, String name, String scheduled, String deadline, int pointCount) {
        PatrolRoute route = routes.saveAndFlush(new PatrolRoute(complex, name, null, ADMIN, current.get()));
        UUID occurrence = UUID.randomUUID();
        Instant start = Instant.parse(scheduled);
        jdbc.update("insert into patrol_occurrences(id,complex_id,route_id,route_name_snapshot,scheduled_at,earliest_start_at,deadline_at,created_at,created_by) values (?,?,?,?,?,?,?,?,?)",
                occurrence, complex, route.id, name, Timestamp.from(start),
                Timestamp.from(start.minusSeconds(600)), at(deadline), Timestamp.from(current.get()), ADMIN);
        List<UUID> points = new ArrayList<>(), assignments = new ArrayList<>();
        for (int i = 0; i < pointCount; i++) {
            Checkpoint point = checkpoints.saveAndFlush(new Checkpoint(complex, name + " point " + i,
                    null, null, ADMIN, current.get()));
            String uid = "%08X".formatted(UID.incrementAndGet());
            CheckpointTagAssignment tag = tags.saveAndFlush(new CheckpointTagAssignment(point, uid,
                    ADMIN, current.get()));
            jdbc.update("insert into occurrence_checkpoints(occurrence_id,complex_id,checkpoint_id,position,name_snapshot) values (?,?,?,?,?)",
                    occurrence, complex, point.id, i + 1, "Historic " + name + " " + i);
            points.add(point.id);
            assignments.add(tag.id);
        }
        return new Fixture(occurrence, route.id, points, assignments);
    }
    private UUID execution(UUID complex, Fixture fixture, String started, String completed) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into patrol_executions(id,occurrence_id,complex_id,guard_id,started_at,completed_at) values (?,?,?,?,?,?)",
                id, fixture.occurrence(), complex, GUARD, at(started), completed == null ? null : at(completed));
        return id;
    }
    private void scans(UUID execution, Fixture fixture, int count, String scannedAt) {
        for (int i = 0; i < count; i++)
            jdbc.update("insert into checkpoint_scans(id,execution_id,occurrence_id,checkpoint_id,position,scanned_at,tag_assignment_id) values (?,?,?,?,?,?,?)",
                    UUID.randomUUID(), execution, fixture.occurrence(), fixture.points().get(i), i + 1,
                    at(scannedAt), fixture.assignments().get(i));
    }

    @Test void timeoutNotificationsCoverUnstartedAndUnfinishedPatrolsAndAreIdempotent() {
        UUID complex = UUID.randomUUID();
        Fixture notStarted = occurrence(complex, "Not started", "2026-10-20T08:00:00Z",
                "2026-10-20T09:00:00Z", 2);
        Fixture unfinished = occurrence(complex, "Unfinished", "2026-10-20T10:00:00Z",
                "2026-10-20T11:00:00Z", 3);
        UUID unfinishedExecution = execution(complex, unfinished, "2026-10-20T10:01:00Z", null);
        scans(unfinishedExecution, unfinished, 1, "2026-10-20T10:30:00Z");

        timeoutNotifier.notifyTimedOut();

        assertThat(jdbc.queryForList(
                "select type from patrol_compliance_notifications where complex_id = ?", String.class, complex))
                .containsExactlyInAnyOrder("NOT_PERFORMED", "TIMEOUT");
        List<String> payloads = jdbc.queryForList(
                "select payload_json from patrol_event_outbox order by created_at", String.class);
        assertThat(payloads).hasSize(2)
                .anyMatch(payload -> payload.contains("\"reason\":\"NOT_PERFORMED\""))
                .anyMatch(payload -> payload.contains("\"reason\":\"TIMEOUT\""));

        timeoutNotifier.notifyTimedOut();

        assertThat(jdbc.queryForObject("select count(*) from patrol_compliance_notifications", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from patrol_event_outbox", Integer.class)).isEqualTo(2);
    }

    @Test void pendingOutboxQueryFindsEventsPastPublishedHistoryAndSkipsActiveClaims() {
        Instant now = current.get();
        for (int i = 0; i < 25; i++) {
            PatrolEventOutboxEntity published = new PatrolEventOutboxEntity(UUID.randomUUID(),
                    "security.patrol.non_compliant", "{}", now.minusSeconds(100 + i));
            published.publishedAt = now.minusSeconds(50);
            eventOutbox.save(published);
        }
        PatrolEventOutboxEntity claimed = new PatrolEventOutboxEntity(UUID.randomUUID(),
                "security.patrol.non_compliant", "{}", now.minusSeconds(30));
        claimed.claimToken = UUID.randomUUID();
        claimed.claimUntil = now.plusSeconds(60);
        eventOutbox.save(claimed);
        PatrolEventOutboxEntity pending = new PatrolEventOutboxEntity(UUID.randomUUID(),
                "security.patrol.non_compliant", "{}", now);
        eventOutbox.save(pending);

        assertThat(eventOutbox.findPending(now, PageRequest.of(0, 20)))
                .extracting(event -> event.eventId)
                .containsExactly(pending.eventId);
    }

    @Test void listDerivesAllStatusesCountsGuardAndStableDescendingOrder() throws Exception {
        UUID complex = UUID.randomUUID(); allow(complex);
        Fixture notPerformed = occurrence(complex, "Not performed", "2026-10-20T09:00:00Z", "2026-10-20T10:00:00Z", 4);
        Fixture incomplete = occurrence(complex, "Incomplete", "2026-10-20T10:00:00Z", "2026-10-20T11:00:00Z", 5);
        Fixture completed = occurrence(complex, "Completed", "2026-10-20T11:00:00Z", "2026-10-20T12:00:00Z", 5);
        Fixture progress = occurrence(complex, "Progress", "2026-10-20T14:00:00Z", "2026-10-20T16:00:00Z", 5);
        Fixture scheduled = occurrence(complex, "Scheduled", "2026-10-20T17:00:00Z", "2026-10-20T18:00:00Z", 5);
        scans(execution(complex, incomplete, "2026-10-20T10:01:00Z", null), incomplete, 3, "2026-10-20T10:10:00Z");
        scans(execution(complex, completed, "2026-10-20T11:01:00Z", "2026-10-20T11:20:00Z"), completed, 5, "2026-10-20T11:20:00Z");
        scans(execution(complex, progress, "2026-10-20T14:01:00Z", null), progress, 3, "2026-10-20T14:20:00Z");
        mvc.perform(secured(base(complex) + "?from=2026-10-20&to=2026-10-20"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].occurrenceId").value(scheduled.occurrence().toString()))
                .andExpect(jsonPath("$[0].status").value("SCHEDULED"))
                .andExpect(jsonPath("$[0].compliance").value("PENDING"))
                .andExpect(jsonPath("$[0].guardId").isEmpty())
                .andExpect(jsonPath("$[1].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$[1].completedCheckpoints").value(3))
                .andExpect(jsonPath("$[1].guardId").value(GUARD.toString()))
                .andExpect(jsonPath("$[2].status").value("COMPLETED"))
                .andExpect(jsonPath("$[2].compliance").value("COMPLIANT"))
                .andExpect(jsonPath("$[2].completedCheckpoints").value(5))
                .andExpect(jsonPath("$[2].completedAt").value("2026-10-20T11:20:00Z"))
                .andExpect(jsonPath("$[3].status").value("INCOMPLETE"))
                .andExpect(jsonPath("$[3].compliance").value("NON_COMPLIANT"))
                .andExpect(jsonPath("$[3].completedCheckpoints").value(3))
                .andExpect(jsonPath("$[4].occurrenceId").value(notPerformed.occurrence().toString()))
                .andExpect(jsonPath("$[4].status").value("NOT_PERFORMED"))
                .andExpect(jsonPath("$[4].completedCheckpoints").value(0));
        assertThat(clockReads.get()).isEqualTo(1);
        mvc.perform(secured(base(complex) + "/" + completed.occurrence()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.compliance").value("COMPLIANT"))
                .andExpect(jsonPath("$.expectedCheckpoints").value(5))
                .andExpect(jsonPath("$.completedCheckpoints").value(5))
                .andExpect(jsonPath("$.guardId").value(GUARD.toString()))
                .andExpect(jsonPath("$.startedAt").value("2026-10-20T11:01:00Z"))
                .andExpect(jsonPath("$.completedAt").value("2026-10-20T11:20:00Z"))
                .andExpect(jsonPath("$.checkpoints.length()").value(5))
                .andExpect(jsonPath("$.checkpoints[4].scannedAt").value("2026-10-20T11:20:00Z"));
        mvc.perform(secured(base(complex) + "/" + incomplete.occurrence()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INCOMPLETE"))
                .andExpect(jsonPath("$.compliance").value("NON_COMPLIANT"))
                .andExpect(jsonPath("$.expectedCheckpoints").value(5))
                .andExpect(jsonPath("$.completedCheckpoints").value(3))
                .andExpect(jsonPath("$.checkpoints[3].scannedAt").isEmpty());
        mvc.perform(secured(base(complex) + "/" + notPerformed.occurrence()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_PERFORMED"))
                .andExpect(jsonPath("$.completedCheckpoints").value(0))
                .andExpect(jsonPath("$.guardId").isEmpty())
                .andExpect(jsonPath("$.startedAt").isEmpty())
                .andExpect(jsonPath("$.completedAt").isEmpty());
    }

    @Test void filtersRangeRouteComplianceAndRejectsBadInput() throws Exception {
        UUID complex = UUID.randomUUID(), foreign = UUID.randomUUID(); allow(complex);
        Fixture a = occurrence(complex, "A", "2026-10-20T14:00:00Z", "2026-10-20T16:00:00Z", 1);
        Fixture b = occurrence(complex, "B", "2026-10-20T10:00:00Z", "2026-10-20T11:00:00Z", 1);
        Fixture f = occurrence(foreign, "Foreign", "2026-10-20T12:00:00Z", "2026-10-20T13:00:00Z", 1);
        scans(execution(complex, b, "2026-10-20T10:01:00Z", "2026-10-20T10:05:00Z"), b, 1, "2026-10-20T10:05:00Z");
        String query = base(complex) + "?from=2026-10-20&to=2026-10-20";
        mvc.perform(secured(query + "&compliance=PENDING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].routeId").value(a.route().toString()));
        mvc.perform(secured(query + "&compliance=COMPLIANT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].routeId").value(b.route().toString()));
        mvc.perform(secured(query + "&compliance=NON_COMPLIANT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(secured(query + "&routeId=" + a.route() + "&compliance=COMPLIANT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(secured(query + "&routeId=" + f.route()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(secured(base(complex) + "?from=2026-10-19&to=2026-10-19"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(secured(base(complex) + "?from=2026-10-01&to=2026-10-31"))
                .andExpect(status().isOk());
        for (String bad : new String[] {base(complex), base(complex) + "?from=2026-10-20",
                base(complex) + "?from=2026-10-21&to=2026-10-20",
                base(complex) + "?from=2026-10-01&to=2026-11-01",
                query + "&routeId=invalid", query + "&compliance=INVALID"})
            mvc.perform(secured(bad)).andExpect(status().isBadRequest());
    }

    @Test void detailUsesHistoricalSnapshotAndNeverExposesTagData() throws Exception {
        UUID complex = UUID.randomUUID(); allow(complex);
        Fixture fixture = occurrence(complex, "Original route", "2026-10-20T10:00:00Z", "2026-10-20T16:00:00Z", 5);
        UUID execution = execution(complex, fixture, "2026-10-20T10:01:00Z", null);
        scans(execution, fixture, 3, "2026-10-20T10:10:00Z");
        jdbc.update("update patrol_routes set name='Changed route' where id=?", fixture.route());
        jdbc.update("update checkpoints set name='Changed checkpoint' where id=?", fixture.points().get(0));
        jdbc.update("update checkpoint_tag_assignments set unassigned_at=?, unassigned_by=? where id=?",
                at("2026-10-20T15:10:00Z"), ADMIN, fixture.assignments().get(0));
        mvc.perform(secured(base(complex) + "/" + fixture.occurrence()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.routeName").value("Original route"))
                .andExpect(jsonPath("$.earliestStartAt").value("2026-10-20T09:50:00Z"))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.compliance").value("PENDING"))
                .andExpect(jsonPath("$.expectedCheckpoints").value(5))
                .andExpect(jsonPath("$.completedCheckpoints").value(3))
                .andExpect(jsonPath("$.checkpoints.length()").value(5))
                .andExpect(jsonPath("$.checkpoints[0].name").value("Historic Original route 0"))
                .andExpect(jsonPath("$.checkpoints[0].position").value(1))
                .andExpect(jsonPath("$.checkpoints[0].scannedAt").value("2026-10-20T10:10:00Z"))
                .andExpect(jsonPath("$.checkpoints[3].scannedAt").isEmpty())
                .andExpect(jsonPath("$.checkpoints[4].position").value(5))
                .andExpect(jsonPath("$.normalizedUid").doesNotExist())
                .andExpect(jsonPath("$.tagAssignmentId").doesNotExist());
        assertThat(clockReads.get()).isEqualTo(1);
    }

    @Test void deadlineBoundaryAndDetailTenantIsolation() throws Exception {
        UUID complex = UUID.randomUUID(), foreign = UUID.randomUUID(); allow(complex);
        Fixture never = occurrence(complex, "Never", "2026-10-20T14:00:00Z", "2026-10-20T16:00:00Z", 2);
        Fixture started = occurrence(complex, "Started", "2026-10-20T14:00:00Z", "2026-10-20T16:00:00Z", 2);
        Fixture outsider = occurrence(foreign, "Outsider", "2026-10-20T14:00:00Z", "2026-10-20T16:00:00Z", 1);
        scans(execution(complex, started, "2026-10-20T14:01:00Z", null), started, 1, "2026-10-20T14:05:00Z");
        current.set(Instant.parse("2026-10-20T15:59:59Z"));
        mvc.perform(secured(base(complex) + "/" + never.occurrence()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.compliance").value("PENDING"))
                .andExpect(jsonPath("$.guardId").isEmpty())
                .andExpect(jsonPath("$.startedAt").isEmpty());
        mvc.perform(secured(base(complex) + "/" + started.occurrence()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        current.set(Instant.parse("2026-10-20T16:00:00Z"));
        mvc.perform(secured(base(complex) + "/" + never.occurrence()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NOT_PERFORMED"))
                .andExpect(jsonPath("$.compliance").value("NON_COMPLIANT"));
        mvc.perform(secured(base(complex) + "/" + started.occurrence()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INCOMPLETE"))
                .andExpect(jsonPath("$.completedCheckpoints").value(1));
        current.set(Instant.parse("2026-10-20T16:00:01Z"));
        mvc.perform(secured(base(complex) + "/" + never.occurrence()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.compliance").value("NON_COMPLIANT"));
        mvc.perform(secured(base(complex) + "/" + outsider.occurrence())).andExpect(status().isNotFound());
        mvc.perform(secured(base(complex) + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test void onlyAuthorizedAdminCanRead() throws Exception {
        UUID complex = UUID.randomUUID();
        String path = base(complex) + "?from=2026-10-20&to=2026-10-20";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        when(authorization.requireAdmin(complex, "Bearer " + TOKEN))
                .thenThrow(new CheckpointApiException(HttpStatus.FORBIDDEN, "Acceso denegado"));
        mvc.perform(secured(path)).andExpect(status().isForbidden());
        mvc.perform(secured(base(complex) + "/" + UUID.randomUUID())).andExpect(status().isForbidden());
    }

    @Test void sameScheduledAtUsesIdTieBreakerAndLocalDateBoundaries() throws Exception {
        UUID complex = UUID.randomUUID(); allow(complex);
        Fixture previousDay = occurrence(complex, "Previous local day", "2026-10-20T04:59:00Z",
                "2026-10-20T05:30:00Z", 1);
        Fixture first = occurrence(complex, "First", "2026-10-20T05:00:00Z",
                "2026-10-20T06:00:00Z", 1);
        Fixture second = occurrence(complex, "Second", "2026-10-20T05:00:00Z",
                "2026-10-20T06:00:00Z", 1);
        UUID lower = jdbc.queryForObject("select id from patrol_occurrences where complex_id=? and scheduled_at=? order by id asc limit 1",
                UUID.class, complex, at("2026-10-20T05:00:00Z"));
        assertThat(lower).isIn(first.occurrence(), second.occurrence());
        mvc.perform(secured(base(complex) + "?from=2026-10-20&to=2026-10-20"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].occurrenceId").value(lower.toString()));
        mvc.perform(secured(base(complex) + "?from=2026-10-19&to=2026-10-19"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].occurrenceId").value(previousDay.occurrence().toString()));
    }

    @Test void inconsistentEmptySnapshotCannotBeReportedAsCompliant() {
        UUID complex = UUID.randomUUID();
        occurrence(complex, "Corrupt empty snapshot", "2026-10-20T10:00:00Z",
                "2026-10-20T11:00:00Z", 0);
        assertThatThrownBy(() -> complianceService.list(complex,
                java.time.LocalDate.parse("2026-10-20"), java.time.LocalDate.parse("2026-10-20"), null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inconsistentes");
    }

    @Test void reportDuringScanCommitHasCoherentCountsAndCompletion() throws Exception {
        UUID complex = UUID.randomUUID(); allow(complex);
        Fixture fixture = occurrence(complex, "Concurrent", "2026-10-20T14:00:00Z",
                "2026-10-20T16:00:00Z", 1);
        UUID execution = execution(complex, fixture, "2026-10-20T14:01:00Z", null);
        AtomicInteger checkpointReads = new AtomicInteger();
        try (var pool = Executors.newSingleThreadExecutor()) {
            doAnswer(invocation -> {
                if (checkpointReads.incrementAndGet() == 1) {
                    var commit = pool.submit(() -> {
                        new TransactionTemplate(transactions).executeWithoutResult(ignored -> {
                            scans(execution, fixture, 1, "2026-10-20T14:05:00Z");
                            jdbc.update("update patrol_executions set completed_at=? where id=?",
                                    at("2026-10-20T14:05:00Z"), execution);
                        });
                    });
                    commit.get();
                }
                return invocation.callRealMethod();
            }).when(complianceRepository).checkpoints(eq(complex), eq(fixture.occurrence()));
            mvc.perform(secured(base(complex) + "/" + fixture.occurrence()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andExpect(jsonPath("$.compliance").value("PENDING"))
                    .andExpect(jsonPath("$.completedCheckpoints").value(0))
                    .andExpect(jsonPath("$.checkpoints[0].scannedAt").isEmpty());
            mvc.perform(secured(base(complex) + "/" + fixture.occurrence()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.compliance").value("COMPLIANT"))
                    .andExpect(jsonPath("$.completedCheckpoints").value(1))
                    .andExpect(jsonPath("$.checkpoints[0].scannedAt").value("2026-10-20T14:05:00Z"));
        }
    }

    @Test void shiftHistoryListsDetailsAndGuardPerformanceForTheAuthorizedComplex() throws Exception {
        UUID complex = UUID.randomUUID(); allow(complex);
        Fixture fixture = occurrence(complex, "Route A", "2026-10-20T12:00:00Z",
                "2026-10-20T14:00:00Z", 2);
        UUID execution = execution(complex, fixture, "2026-10-20T12:01:00Z",
                "2026-10-20T12:20:00Z");
        scans(execution, fixture, 2, "2026-10-20T12:20:00Z");
        jdbc.update("insert into patrol_guards_snapshot(guard_id,complex_id,full_name) values (?,?,?)",
                GUARD, complex, "Ana Guardia");
        String shiftBase = "/api/security/complexes/" + complex;

        mvc.perform(secured(shiftBase + "/patrol-shifts?from=2026-10-20&to=2026-10-20&guardId=" + GUARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].shiftType").value("DAY"))
                .andExpect(jsonPath("$[0].date").value("2026-10-20"))
                .andExpect(jsonPath("$[0].expectedRounds").value(1))
                .andExpect(jsonPath("$[0].completedRounds").value(1))
                .andExpect(jsonPath("$[0].pointsExpected").value(2))
                .andExpect(jsonPath("$[0].pointsScanned").value(2))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].goalMet").isEmpty());

        mvc.perform(secured(shiftBase + "/patrol-shifts/detail?shiftType=DAY&date=2026-10-20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rounds.length()").value(1))
                .andExpect(jsonPath("$.rounds[0].routeName").value("Route A"))
                .andExpect(jsonPath("$.rounds[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.rounds[0].guard.name").value("Ana Guardia"))
                .andExpect(jsonPath("$.rounds[0].pointsScanned").value(2))
                .andExpect(jsonPath("$.rounds[0].occurrenceId").value(fixture.occurrence().toString()));

        mvc.perform(secured(shiftBase + "/patrol-guards/" + GUARD
                + "/summary?from=2026-10-20&to=2026-10-20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guardName").value("Ana Guardia"))
                .andExpect(jsonPath("$.roundsPerformed").value(1))
                .andExpect(jsonPath("$.shiftsWithParticipation").value(1))
                .andExpect(jsonPath("$.averageRoundsPerShift").value(1.0))
                .andExpect(jsonPath("$.routes[0]").value("Route A"));
    }

    @Test void shiftHistoryIncompleteFilterReturnsClosedShiftsWithUnmetPointGoals() throws Exception {
        UUID complex = UUID.randomUUID(); allow(complex);
        Fixture fixture = occurrence(complex, "Incomplete route", "2026-10-19T14:00:00Z",
                "2026-10-19T16:00:00Z", 2);
        UUID execution = execution(complex, fixture, "2026-10-19T14:01:00Z", null);
        scans(execution, fixture, 1, "2026-10-19T14:30:00Z");

        mvc.perform(secured("/api/security/complexes/" + complex
                + "/patrol-shifts?from=2026-10-19&to=2026-10-19&onlyIncomplete=true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].shiftType").value("DAY"))
                .andExpect(jsonPath("$[0].status").value("CLOSED"))
                .andExpect(jsonPath("$[0].goalMet").value(false))
                .andExpect(jsonPath("$[0].pointsExpected").value(2))
                .andExpect(jsonPath("$[0].pointsScanned").value(1));
    }
}
