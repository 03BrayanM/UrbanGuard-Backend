package co.edu.unicauca.security_service;

import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.client.MediaStorage;
import co.edu.unicauca.security_service.dto.request.CreatePatrolReportRequest;
import co.edu.unicauca.security_service.service.PatrolReportService;
import co.edu.unicauca.security_service.repository.PatrolReportJpaRepository;
import co.edu.unicauca.security_service.repository.PatrolReportOutboxJpaRepository;
import co.edu.unicauca.security_service.repository.PatrolReportRequestJpaRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockPart;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PatrolReportPostgresTests {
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

    private static final Instant NOW = Instant.parse("2026-10-23T16:00:00Z");
    @MockitoBean Clock clock;
    @MockitoBean MediaStorage media;
    @MockitoBean CommunityAuthorizationClient authorization;
    @MockitoBean JwtDecoder decoder;
    @Autowired JdbcTemplate db;
    @Autowired PatrolReportService service;
    @Autowired PatrolReportJpaRepository reportEntities;
    @Autowired PatrolReportRequestJpaRepository requestEntities;
    @Autowired PatrolReportOutboxJpaRepository outboxEntities;
    @Autowired MockMvc mvc;
    UUID complex;
    UUID guard;
    MockMultipartFile image;

    @BeforeEach void setup() throws Exception {
        db.update("delete from patrol_report_outbox");
        db.update("delete from patrol_reports");
        db.update("delete from patrol_report_requests");
        db.update("delete from guard_active_claims");
        db.update("delete from patrol_executions");
        db.update("delete from occurrence_checkpoints");
        db.update("delete from patrol_occurrences");
        db.update("delete from checkpoints");
        db.update("delete from patrol_routes");
        complex = UUID.randomUUID();
        guard = UUID.randomUUID();
        when(clock.instant()).thenReturn(NOW);
        when(decoder.decode("report-token")).thenReturn(org.springframework.security.oauth2.jwt.Jwt
                .withTokenValue("report-token").header("alg", "none").claim("sub", "report-test").build());
        var buffer = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", buffer);
        image = new MockMultipartFile("image", "evidence.png", "image/png", buffer.toByteArray());
        when(media.upload(any(byte[].class), anyString())).thenAnswer(call ->
                new MediaStorage.Asset(UUID.randomUUID().toString(), call.getArgument(1), "image",
                        "authenticated", "png", image.getSize(), 2, 2));
    }

    private UUID execution(UUID owner, boolean finished, boolean expired, UUID checkpoint) {
        UUID route = UUID.randomUUID(), occurrence = UUID.randomUUID(), execution = UUID.randomUUID();
        db.update("insert into patrol_routes(id,complex_id,name,active,created_at,created_by) values (?,?,?,true,?,?)",
                route, complex, "Route " + route, java.sql.Timestamp.from(NOW), owner);
        db.update("insert into patrol_occurrences(id,complex_id,route_id,route_name_snapshot,scheduled_at,earliest_start_at,deadline_at,created_at,created_by) values (?,?,?,?,?,?,?,?,?)",
                occurrence, complex, route, "Route", java.sql.Timestamp.from(NOW.minusSeconds(600)),
                java.sql.Timestamp.from(NOW.minusSeconds(1200)),
                java.sql.Timestamp.from(expired ? NOW : NOW.plusSeconds(3600)), java.sql.Timestamp.from(NOW), owner);
        if (checkpoint != null) {
            db.update("insert into checkpoints(id,complex_id,name,active,created_at,created_by,updated_at) values (?,?,?,true,?,?,?)",
                    checkpoint, complex, "Point", java.sql.Timestamp.from(NOW), owner, java.sql.Timestamp.from(NOW));
            db.update("insert into occurrence_checkpoints(occurrence_id,complex_id,checkpoint_id,position,name_snapshot) values (?,?,?,?,?)",
                    occurrence, complex, checkpoint, 1, "Point");
        }
        db.update("insert into patrol_executions(id,occurrence_id,complex_id,guard_id,started_at,completed_at) values (?,?,?,?,?,?)",
                execution, occurrence, complex, owner, java.sql.Timestamp.from(NOW.minusSeconds(300)),
                finished ? java.sql.Timestamp.from(NOW.minusSeconds(60)) : null);
        return execution;
    }

    @Test void createsAtomicReportAndOutboxAndReplaysSameKey() {
        var request = new CreatePatrolReportRequest("Broken gate", null, null);
        var created = service.create(complex, guard, request, image, "key-1");
        assertThat(created.description()).isEqualTo("Broken gate");
        assertThat(created.hasImage()).isTrue();
        assertThat(db.queryForObject("select count(*) from patrol_reports", Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("select count(*) from patrol_report_outbox", Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("select routing_key from patrol_report_outbox", String.class))
                .isEqualTo("security.patrol-report.created");
        assertThat(service.create(complex, guard, request, image, "key-1")).isEqualTo(created);
        verify(media, times(1)).upload(any(byte[].class), anyString());
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("Different", null, null), image, "key-1"))
                .isInstanceOf(PatrolApiException.class).hasMessageContaining("Clave reutilizada");
    }

    @Test void jpaEntitiesMapAllThreeV4TablesAndExpireOnlyTechnicalRequest() {
        var created = service.create(complex, guard,
                new CreatePatrolReportRequest("JPA mapping", null, null), image, "jpa-key");
        var report = reportEntities.findByIdAndComplexId(created.reportId(), complex).orElseThrow();
        assertThat(report.toDomain().view()).isEqualTo(created);

        UUID requestId = db.queryForObject("select id from patrol_report_requests where report_id=?",
                UUID.class, created.reportId());
        var request = requestEntities.findById(requestId).orElseThrow();
        assertThat(request.idempotencyKey).isEqualTo("jpa-key");
        assertThat(request.status).isEqualTo("COMPLETED");

        UUID eventId = db.queryForObject("select event_id from patrol_report_outbox where report_id=?",
                UUID.class, created.reportId());
        var event = outboxEntities.findById(eventId).orElseThrow();
        assertThat(event.routingKey).isEqualTo("security.patrol-report.created");
        assertThat(event.payloadJson).contains(created.reportId().toString());

        db.update("update patrol_report_requests set expires_at=? where id=?",
                java.sql.Timestamp.from(NOW.minusSeconds(1)), requestId);
        assertThat(requestEntities.deleteCompletedExpired(NOW)).isEqualTo(1);
        assertThat(requestEntities.findById(requestId)).isEmpty();
        assertThat(reportEntities.findById(created.reportId())).isPresent();
        assertThat(outboxEntities.findById(eventId)).isPresent();
    }

    @Test void jpaReportAndOutboxRollbackTogetherWhenFinalRequestUpdateFails() {
        db.execute("""
                CREATE FUNCTION ug43_reject_completion() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'forced completion failure'; END $$
                """);
        db.execute("""
                CREATE TRIGGER ug43_reject_completion_trigger BEFORE UPDATE ON patrol_report_requests
                FOR EACH ROW WHEN (NEW.status = 'COMPLETED') EXECUTE FUNCTION ug43_reject_completion()
                """);
        try {
            assertThatThrownBy(() -> service.create(complex, guard,
                    new CreatePatrolReportRequest("Rollback", null, null), image, "rollback-key"))
                    .isInstanceOf(PatrolApiException.class);
            assertThat(db.queryForObject("select count(*) from patrol_reports", Integer.class)).isZero();
            assertThat(db.queryForObject("select count(*) from patrol_report_outbox", Integer.class)).isZero();
            assertThat(db.queryForObject("select status from patrol_report_requests where idempotency_key=?",
                    String.class, "rollback-key")).isEqualTo("UPLOADED");
        } finally {
            db.execute("DROP TRIGGER ug43_reject_completion_trigger ON patrol_report_requests");
            db.execute("DROP FUNCTION ug43_reject_completion()");
        }
    }

    @Test void validatesExecutionOwnerDeadlineAndSnapshot() {
        UUID point = UUID.randomUUID();
        UUID active = execution(guard, false, false, point);
        var created = service.create(complex, guard,
                new CreatePatrolReportRequest("At checkpoint", active, point), image, "key-2");
        assertThat(created.executionId()).isEqualTo(active);
        assertThat(created.checkpointId()).isEqualTo(point);
        assertThatThrownBy(() -> service.create(complex, UUID.randomUUID(),
                new CreatePatrolReportRequest("Other guard", active, null), image, "key-3"))
                .isInstanceOf(PatrolApiException.class);
        UUID finished = execution(guard, true, false, null);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("Late", finished, null), image, "key-4"))
                .isInstanceOf(PatrolApiException.class);
        UUID expired = execution(guard, false, true, null);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("Expired", expired, null), image, "key-5"))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("Wrong point", active, UUID.randomUUID()), image, "key-6"))
                .isInstanceOf(PatrolApiException.class);
    }

    @Test void guardsOwnershipTenantFiltersAndImageAccess() {
        var first = service.create(complex, guard, new CreatePatrolReportRequest("A", null, null), image, "a");
        UUID otherGuard = UUID.randomUUID();
        var second = service.create(complex, otherGuard,
                new CreatePatrolReportRequest("B", null, null), image, "b");
        LocalDate day = LocalDate.of(2026, 10, 23);
        assertThat(service.mine(complex, guard, day, day)).extracting("reportId").containsExactly(first.reportId());
        assertThat(service.all(complex, null, day, day)).hasSize(2);
        assertThat(service.all(complex, UUID.randomUUID(), day, day)).isEmpty();
        assertThat(service.detail(complex, first.reportId(), guard, false)).isEqualTo(first);
        assertThat(service.detail(complex, second.reportId(), guard, true)).isEqualTo(second);
        assertThatThrownBy(() -> service.detail(complex, second.reportId(), guard, false))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.detail(UUID.randomUUID(), first.reportId(), guard, true))
                .isInstanceOf(PatrolApiException.class);
        when(media.temporaryAccess(any(), any())).thenReturn("https://temporary.example/image");
        var access = service.imageAccess(complex, first.reportId(), guard, false);
        assertThat(access.expiresAt()).isEqualTo(NOW.plusSeconds(300));
        assertThat(access.url()).isEqualTo("https://temporary.example/image");
        assertThatThrownBy(() -> service.mine(complex, guard, day.plusDays(1), day))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.all(complex, null, day.minusDays(31), day))
                .isInstanceOf(PatrolApiException.class);
    }

    @Test void failedUploadLeavesNoReportAndSameKeyCanRetry() {
        var request = new CreatePatrolReportRequest("Gate", null, null);
        when(media.upload(any(byte[].class), anyString()))
                .thenThrow(new IllegalStateException("storage unavailable"))
                .thenAnswer(call -> new MediaStorage.Asset(UUID.randomUUID().toString(),
                        call.getArgument(1), "image", "authenticated", "png", image.getSize(), 2, 2));
        assertThatThrownBy(() -> service.create(complex, guard, request, image, "retry-key"))
                .isInstanceOf(PatrolApiException.class);
        assertThat(db.queryForObject("select count(*) from patrol_reports", Integer.class)).isZero();
        assertThat(db.queryForObject("select count(*) from patrol_report_outbox", Integer.class)).isZero();
        var retried = service.create(complex, guard, request, image, "retry-key");
        assertThat(retried.description()).isEqualTo("Gate");
        assertThat(db.queryForObject("select count(*) from patrol_reports", Integer.class)).isEqualTo(1);
    }

    @Test void rejectsMalformedMetadataAndMissingIdempotencyWithoutPersisting() {
        assertThatThrownBy(() -> service.create(complex, guard, null, image, "key"))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("   ", null, null), image, "key"))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("x".repeat(1001), null, null), image, "key"))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("Point", null, UUID.randomUUID()), image, "key"))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("Valid", null, null), image, null))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("Valid", null, null), image, " "))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> service.create(complex, guard,
                new CreatePatrolReportRequest("Valid", null, null), image, "k".repeat(121)))
                .isInstanceOf(PatrolApiException.class);
        assertThat(db.queryForObject("select count(*) from patrol_reports", Integer.class)).isZero();
    }

    @Test void httpRequiresJwtGuardAndExactMultipartAndRestrictsReads() throws Exception {
        String base = "/api/complexes/" + complex + "/patrol-reports";
        var metadata = new MockMultipartFile("metadata", "metadata.json", "application/json; charset=UTF-8",
                "{\"description\":\"Broken gate\",\"category\":\"SECURITY\"}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(multipart(base).file(metadata).file(image).header("Idempotency-Key", "http-1"))
                .andExpect(status().isUnauthorized());
        when(authorization.requireGuard(complex, "Bearer report-token")).thenReturn(guard);
        var secured = multipart(base).file(metadata).file(image).header("Idempotency-Key", "http-1")
                .header("Authorization", "Bearer report-token")
                .with(jwt().jwt(j -> j.tokenValue("report-token")));
        var action = mvc.perform(secured);
        assertThat(((org.springframework.mock.web.MockMultipartHttpServletRequest) action.andReturn().getRequest())
                .getMultiFileMap().keySet()).containsExactlyInAnyOrder("metadata", "image");
        action.andExpect(status().isCreated())
                .andExpect(jsonPath("$.description").value("Broken gate"))
                .andExpect(jsonPath("$.category").value("SECURITY"));
        MockPart jsonPart = new MockPart("metadata", "{\"description\":\"Part without filename\"}"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        jsonPart.getHeaders().setContentType(org.springframework.http.MediaType.parseMediaType(
                "application/json; charset=UTF-8"));
        MockPart imagePart = new MockPart("image", "evidence.png", image.getBytes());
        imagePart.getHeaders().setContentType(org.springframework.http.MediaType.IMAGE_PNG);
        mvc.perform(multipart(base).part(jsonPart, imagePart)
                .header("Idempotency-Key", "http-parts")
                .header("Authorization", "Bearer report-token")
                .with(jwt().jwt(j -> j.tokenValue("report-token"))))
                .andExpect(status().isCreated());
        mvc.perform(multipart(base).part(jsonPart, imagePart,
                new MockPart("extra", "text".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .header("Idempotency-Key", "http-extra")
                .header("Authorization", "Bearer report-token")
                .with(jwt().jwt(j -> j.tokenValue("report-token"))))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart(base).file(metadata).file(image)
                .file(new MockMultipartFile("extra", new byte[]{1}))
                .header("Idempotency-Key", "http-2")
                .header("Authorization", "Bearer report-token")
                .with(jwt().jwt(j -> j.tokenValue("report-token"))))
                .andExpect(status().isBadRequest());
        var forbiddenMetadata = new MockMultipartFile("metadata", "metadata.json", "application/json",
                "{\"description\":\"Attempt\",\"guardId\":\"00000000-0000-0000-0000-000000000001\"}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(multipart(base).file(forbiddenMetadata).file(image)
                .header("Idempotency-Key", "http-unknown")
                .header("Authorization", "Bearer report-token")
                .with(jwt().jwt(j -> j.tokenValue("report-token"))))
                .andExpect(status().isBadRequest());
        mvc.perform(get(base + "/mine?from=2026-10-23&to=2026-10-23")
                .header("Authorization", "Bearer report-token")
                .with(jwt().jwt(j -> j.tokenValue("report-token"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        when(authorization.requireAdmin(complex, "Bearer report-token"))
                .thenThrow(new CheckpointApiException(HttpStatus.FORBIDDEN, "Forbidden"));
        mvc.perform(get(base + "?from=2026-10-23&to=2026-10-23")
                .header("Authorization", "Bearer report-token")
                .with(jwt().jwt(j -> j.tokenValue("report-token"))))
                .andExpect(status().isForbidden());
    }
}
