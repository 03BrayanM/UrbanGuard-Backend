package co.edu.unicauca.security_service;

import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.service.CheckpointStore;
import co.edu.unicauca.security_service.repository.CheckpointTagRepository;
import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BootstrapPostgresTests {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @Container
    static final GenericContainer<?> RABBIT = new GenericContainer<>(DockerImageName.parse("rabbitmq:4-alpine"))
        .withExposedPorts(5672)
        .withEnv("RABBITMQ_DEFAULT_USER", "test-user")
        .withEnv("RABBITMQ_DEFAULT_PASS", "test-password");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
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

    @MockitoBean
    JwtDecoder jwtDecoder;
    @MockitoBean
    CommunityAuthorizationClient authorization;
    @Autowired CheckpointStore store;
    @Autowired CheckpointRepository checkpoints;
    @Autowired CheckpointTagRepository tags;
    @Autowired JdbcTemplate jdbc;
    @Autowired
    DataSource dataSource;
    @Autowired
    Flyway flyway;
    @Autowired
    CachingConnectionFactory rabbitConnectionFactory;
    @Autowired
    MockMvc mvc;

    @Test
    void usesOwnPostgresDatabaseAndAppliesCheckpointMigration() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getCatalog()).isEqualTo(POSTGRES.getDatabaseName());
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
        }
        assertThat(flyway.info().applied())
            .extracting(migration -> migration.getVersion().getVersion())
            .contains("11");
    }

    @Test
    void exposesHealthAndBindsRabbitConfiguration() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        assertThat(rabbitConnectionFactory.getHost()).isEqualTo(RABBIT.getHost());
        assertThat(rabbitConnectionFactory.getUsername()).isEqualTo("test-user");
        try (var connection = rabbitConnectionFactory.createConnection()) {
            assertThat(connection.isOpen()).isTrue();
        }
    }

    private static final String TOKEN = "test-token";
    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000123");

    private void admin(UUID complex) {
        when(jwtDecoder.decode(TOKEN)).thenReturn(org.springframework.security.oauth2.jwt.Jwt.withTokenValue(TOKEN)
                .header("alg", "none").claim("sub", "test-admin").build());
        when(authorization.requireAdmin(complex, "Bearer " + TOKEN)).thenReturn(ACTOR);
    }

    @Test
    void createsListsPatchesAndReplacesWithHistoryAndTenantIsolation() throws Exception {
        UUID complex = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        admin(complex);
        admin(other);
        String base = "/api/complexes/" + complex + "/checkpoints";
        String created = mvc.perform(post(base).with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Gate\",\"uid\":\"04:63:22:e3:3f:02:89\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertThat(created).contains("046322E33F0289").contains("Gate");
        UUID id = checkpoints.findByComplexIdOrderByNameAscIdAsc(complex).getFirst().id;
        assertThat(tags.findByCheckpoint_IdAndUnassignedAtIsNull(id)).isPresent();
        mvc.perform(get(base).with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isOk());
        mvc.perform(get("/api/complexes/" + other + "/checkpoints/" + id)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN))).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());
        mvc.perform(patch(base + "/" + id).with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false,\"description\":\"Lobby\"}"))
                .andExpect(status().isOk());
        assertThat(checkpoints.findById(id).orElseThrow().active).isFalse();
        mvc.perform(post(base + "/" + id + "/tag-assignments").with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"uid\":\"04-63-22-E3-3F-02-89\"}"))
                .andExpect(status().isConflict());
        mvc.perform(post(base + "/" + id + "/tag-assignments").with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"uid\":\"01-02-03-04\"}"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_tag_assignments where checkpoint_id = ?", Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_tag_assignments where checkpoint_id = ? and unassigned_at is not null and unassigned_by = ?", Integer.class, id, ACTOR)).isEqualTo(1);
        assertThat(tags.findByCheckpoint_IdAndUnassignedAtIsNull(id).orElseThrow().normalizedUid).isEqualTo("01020304");
    }

    @Test
    void databasePreventsConcurrentDuplicateUid() throws Exception {
        UUID complex = UUID.randomUUID();
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var tasks = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                ready.countDown();
                go.await();
                try { store.create(complex, "Gate " + i, null, null, "AABBCCDD", ACTOR); return true; }
                catch (org.springframework.dao.DataIntegrityViolationException ex) { return false; }
            })).toList();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            assertThat(tasks.get(0).get(10, TimeUnit.SECONDS) ^ tasks.get(1).get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_tag_assignments where normalized_uid = 'AABBCCDD' and unassigned_at is null", Integer.class)).isEqualTo(1);
    }

    @Test
    void rejectsInvalidBodiesAndKeepsReservationWhenInactive() throws Exception {
        UUID complex = UUID.randomUUID();
        admin(complex);
        String base = "/api/complexes/" + complex + "/checkpoints";
        var created = mvc.perform(post(base).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Entry\",\"uid\":\"10203040\"}"))
                .andExpect(status().isCreated()).andReturn();
        UUID id = checkpoints.findByComplexIdOrderByNameAscIdAsc(complex).getFirst().id;
        mvc.perform(patch(base + "/" + id).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isOk());
        mvc.perform(post(base).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Other\",\"uid\":\"10:20:30:40\"}"))
                .andExpect(status().isConflict());
        mvc.perform(get(base + "?active=false").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk());
        mvc.perform(get(base + "?active=not-boolean").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isBadRequest());
        for (String bad : new String[] {"{}", "{\"name\":\"\",\"uid\":\"01020304\"}",
                "{\"name\":\"X\",\"uid\":\"01:02-03:04\"}",
                "{\"name\":\"X\",\"uid\":\"01020304\",\"createdBy\":\"fake\"}",
                "{\"name\":\"X\",\"uid\":\"01020304\"}{}"}) {
            mvc.perform(post(base).header("Authorization", "Bearer " + TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
        }
        for (String bad : new String[] {"{}", "{\"active\":null}", "{\"name\":null}",
                "{\"name\":\"" + "A".repeat(121) + "\"}"}) {
            mvc.perform(patch(base + "/" + id).header("Authorization", "Bearer " + TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
        }
        mvc.perform(patch(base + "/" + id).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":true,\"description\":null}"))
                .andExpect(status().isOk());
        assertThat(tags.findByCheckpoint_IdAndUnassignedAtIsNull(id).orElseThrow().normalizedUid).isEqualTo("10203040");
    }

    @Test
    void requestDtosPreserveCreateValidationAndErrorBodies() throws Exception {
        UUID complex = UUID.randomUUID();
        admin(complex);
        String base = "/api/complexes/" + complex + "/checkpoints";
        for (String body : new String[] {
                "{\"uid\":\"01020304\"}",
                "{\"name\":\" \",\"uid\":\"01020304\"}",
                "{\"name\":\"" + "A".repeat(121) + "\",\"uid\":\"01020304\"}",
                "{\"name\":\"Gate\"}",
                "{\"name\":\"Gate\",\"uid\":123}",
                "{\"name\":\"Gate\",\"uid\":\"01020304\",\"unexpected\":true}",
                "{\"name\":123,\"uid\":\"01020304\"}",
                "{\"name\":\"Gate\",\"uid\":\"01020304\",\"location\":false}",
                "{\"name\":\"Gate\",\"uid\":\"01020304\",\"description\":\"" + "D".repeat(501) + "\"}",
                "[]", "{broken", "{\"name\":\"Gate\",\"uid\":\"01020304\"}{}" }) {
            var response = mvc.perform(post(base).header("Authorization", "Bearer " + TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andReturn().getResponse();
            assertThat(response.getContentAsString()).as(body).isEqualTo("{\"message\":\"Cuerpo inválido\"}");
        }
        var malformed = mvc.perform(post(base).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Gate\",\"uid\":\"01:02-03:04\"}"))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
        assertThat(malformed.getContentAsString()).isEqualTo("{\"message\":\"UID inválido\"}");
        assertThat(checkpoints.findByComplexIdOrderByNameAscIdAsc(complex)).isEmpty();
    }

    @Test
    void patchDtoPreservesAbsentAndExplicitNullAndStrictValidation() throws Exception {
        UUID complex = UUID.randomUUID();
        admin(complex);
        String base = "/api/complexes/" + complex + "/checkpoints";
        mvc.perform(post(base).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Original\",\"description\":\"Keep\",\"location\":\"Lobby\",\"uid\":\"11112222\"}"))
                .andExpect(status().isCreated());
        UUID id = checkpoints.findByComplexIdOrderByNameAscIdAsc(complex).getFirst().id;
        String path = base + "/" + id;
        mvc.perform(patch(path).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Renamed\"}"))
                .andExpect(status().isOk());
        assertThat(checkpoints.findById(id).orElseThrow().description).isEqualTo("Keep");
        assertThat(checkpoints.findById(id).orElseThrow().location).isEqualTo("Lobby");
        mvc.perform(patch(path).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":null}"))
                .andExpect(status().isOk());
        assertThat(checkpoints.findById(id).orElseThrow().description).isNull();
        assertThat(checkpoints.findById(id).orElseThrow().location).isEqualTo("Lobby");
        mvc.perform(patch(path).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"location\":null}"))
                .andExpect(status().isOk());
        assertThat(checkpoints.findById(id).orElseThrow().location).isNull();
        assertThat(checkpoints.findById(id).orElseThrow().name).isEqualTo("Renamed");
        for (String body : new String[] {"{}", "{\"name\":null}", "{\"active\":null}",
                "{\"active\":\"false\"}", "{\"unknown\":1}", "{\"nonEmpty\":true}",
                "{\"nameValid\":true}", "{\"name\":123}",
                "{\"description\":false}", "{\"location\":\"" + "L".repeat(201) + "\"}",
                "{\"name\":\"" + "N".repeat(121) + "\"}", "{broken"}) {
            var response = mvc.perform(patch(path).header("Authorization", "Bearer " + TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andReturn().getResponse();
            assertThat(response.getContentAsString()).as(body).isEqualTo("{\"message\":\"Cuerpo inválido\"}");
        }
        assertThat(checkpoints.findById(id).orElseThrow().name).isEqualTo("Renamed");
    }

    @Test
    void replacementDtoPreservesValidationAndActiveAssignment() throws Exception {
        UUID complex = UUID.randomUUID();
        admin(complex);
        String base = "/api/complexes/" + complex + "/checkpoints";
        mvc.perform(post(base).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Tag\",\"uid\":\"33334444\"}"))
                .andExpect(status().isCreated());
        UUID id = checkpoints.findByComplexIdOrderByNameAscIdAsc(complex).getFirst().id;
        String path = base + "/" + id + "/tag-assignments";
        for (String body : new String[] {"{}", "{\"uid\":null}", "{\"uid\":123}",
                "{\"uid\":\"\"}", "{\"uid\":\"01020304\",\"unexpected\":true}", "[]", "{broken"}) {
            var response = mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                    .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andReturn().getResponse();
            assertThat(response.getContentAsString()).as(body).isEqualTo("{\"message\":\"Cuerpo inválido\"}");
        }
        var malformed = mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content("{\"uid\":\"01:02-03:04\"}"))
                .andExpect(status().isBadRequest()).andReturn().getResponse();
        assertThat(malformed.getContentAsString()).isEqualTo("{\"message\":\"UID inválido\"}");
        assertThat(tags.findByCheckpoint_IdAndUnassignedAtIsNull(id).orElseThrow().normalizedUid).isEqualTo("33334444");
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_tag_assignments where checkpoint_id = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void replacementConflictRollsBackAndOldUidCanBeReused() {
        UUID complex = UUID.randomUUID();
        UUID a = store.create(complex, "A", null, null, "11111111", ACTOR).checkpointId();
        UUID b = store.create(complex, "B", null, null, "22222222", ACTOR).checkpointId();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> store.replace(complex, a, "22222222", ACTOR))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(tags.findByCheckpoint_IdAndUnassignedAtIsNull(a).orElseThrow().normalizedUid).isEqualTo("11111111");
        store.replace(complex, a, "33333333", ACTOR);
        store.replace(complex, b, "11111111", ACTOR);
        assertThat(tags.findByCheckpoint_IdAndUnassignedAtIsNull(b).orElseThrow().normalizedUid).isEqualTo("11111111");
    }

    @Test
    void concurrentReplacementsOnSameCheckpointKeepOneActiveAssignment() throws Exception {
        UUID complex = UUID.randomUUID();
        UUID id = store.create(complex, "Concurrent", null, null, "41414141", ACTOR).checkpointId();
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { ready.countDown(); go.await(); store.replace(complex, id, "42424242", ACTOR); return true; });
            var second = pool.submit(() -> { ready.countDown(); go.await(); store.replace(complex, id, "43434343", ACTOR); return true; });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_tag_assignments where checkpoint_id = ?", Integer.class, id)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_tag_assignments where checkpoint_id = ? and unassigned_at is null", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void concurrentReplacementToSameUidHasOneWinnerAndRollback() throws Exception {
        UUID complex = UUID.randomUUID();
        UUID a = store.create(complex, "First", null, null, "51515151", ACTOR).checkpointId();
        UUID b = store.create(complex, "Second", null, null, "52525252", ACTOR).checkpointId();
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { ready.countDown(); go.await(); try { store.replace(complex, a, "53535353", ACTOR); return true; } catch (org.springframework.dao.DataIntegrityViolationException ex) { return false; } });
            var second = pool.submit(() -> { ready.countDown(); go.await(); try { store.replace(complex, b, "53535353", ACTOR); return true; } catch (org.springframework.dao.DataIntegrityViolationException ex) { return false; } });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS) ^ second.get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.queryForObject("select count(*) from checkpoint_tag_assignments where normalized_uid = '53535353' and unassigned_at is null", Integer.class)).isEqualTo(1);
        assertThat(tags.findByCheckpoint_IdAndUnassignedAtIsNull(a)).isPresent();
        assertThat(tags.findByCheckpoint_IdAndUnassignedAtIsNull(b)).isPresent();
    }

    @Test
    void concurrentPatchesMergeFieldsAndNoOpPreservesUpdatedAt() throws Exception {
        UUID complex = UUID.randomUUID();
        UUID id = store.create(complex, "Original", null, null, "61616161", ACTOR).checkpointId();
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { ready.countDown(); go.await(); store.patch(complex, id, true, "Updated", false, null, false, null, false, null); return true; });
            var second = pool.submit(() -> { ready.countDown(); go.await(); store.patch(complex, id, false, null, true, "Description", false, null, false, null); return true; });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS)).isTrue();
        }
        var state = checkpoints.findById(id).orElseThrow();
        assertThat(state.name).isEqualTo("Updated");
        assertThat(state.description).isEqualTo("Description");
        var before = state.updatedAt;
        store.patch(complex, id, true, "Updated", true, "Description", false, null, false, null);
        assertThat(checkpoints.findById(id).orElseThrow().updatedAt).isEqualTo(before);
    }

    @Test
    void deniedMembershipNeverMutatesCheckpoint() throws Exception {
        UUID complex = UUID.randomUUID();
        when(jwtDecoder.decode(TOKEN)).thenReturn(org.springframework.security.oauth2.jwt.Jwt.withTokenValue(TOKEN)
                .header("alg", "none").claim("sub", "resident").build());
        when(authorization.requireAdmin(complex, "Bearer " + TOKEN))
                .thenThrow(new CheckpointApiException(org.springframework.http.HttpStatus.FORBIDDEN, "Acceso denegado"));
        mvc.perform(post("/api/complexes/" + complex + "/checkpoints")
                .header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Denied\",\"uid\":\"01020304\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/complexes/" + complex + "/checkpoints")
                .header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{broken"))
                .andExpect(status().isForbidden());
        assertThat(checkpoints.findByComplexIdOrderByNameAscIdAsc(complex)).isEmpty();
    }

    @Test
    void databaseEnforcesLocalForeignKeyAndOneActiveTagPerCheckpoint() {
        UUID complex = UUID.randomUUID();
        UUID id = store.create(complex, "DB checks", null, null, "71717171", ACTOR).checkpointId();
        String insert = "insert into checkpoint_tag_assignments(id,checkpoint_id,normalized_uid,assigned_at,assigned_by) values (?,?,?,?,?)";
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> jdbc.update(insert,
                UUID.randomUUID(), id, "72727272", java.sql.Timestamp.from(java.time.Instant.now()), ACTOR)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> jdbc.update(insert,
                UUID.randomUUID(), UUID.randomUUID(), "73737373", java.sql.Timestamp.from(java.time.Instant.now()), ACTOR)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> jdbc.update(insert,
                UUID.randomUUID(), id, "not-hex", java.sql.Timestamp.from(java.time.Instant.now()), ACTOR)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
