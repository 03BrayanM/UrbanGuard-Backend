package co.edu.unicauca.security_service;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.request.CreatePatrolRouteRequest;
import co.edu.unicauca.security_service.dto.request.RouteScheduleRequest;
import co.edu.unicauca.security_service.entity.Checkpoint;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteScheduleRepository;
import co.edu.unicauca.security_service.service.CheckpointStore;
import co.edu.unicauca.security_service.service.PatrolRouteStore;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PatrolRoutePostgresTests {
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

    private static final String TOKEN = "route-test-token";
    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000123");
    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean CommunityAuthorizationClient authorization;
    @Autowired MockMvc mvc;
    @Autowired CheckpointRepository checkpoints;
    @Autowired PatrolRouteRepository routes;
    @Autowired PatrolRouteStore store;
    @Autowired CheckpointStore checkpointStore;
    @Autowired PatrolRouteScheduleRepository scheduleRepo;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;

    private void admin(UUID complex) {
        when(jwtDecoder.decode(TOKEN)).thenReturn(org.springframework.security.oauth2.jwt.Jwt.withTokenValue(TOKEN)
                .header("alg", "none").claim("sub", "test-admin").build());
        when(authorization.requireAdmin(complex, "Bearer " + TOKEN)).thenReturn(ACTOR);
    }

    private Checkpoint point(UUID complex, String name) {
        return checkpoints.saveAndFlush(new Checkpoint(complex, name, null, null, ACTOR, Instant.now()));
    }

    private static CreatePatrolRouteRequest request(String name, UUID... ids) {
        var request = new CreatePatrolRouteRequest();
        request.setName(name);
        request.setCheckpointIds(List.of(ids));
        return request;
    }

    private static String body(String name, UUID... ids) {
        String quoted = java.util.Arrays.stream(ids).map(id -> "\"" + id + "\"")
                .collect(java.util.stream.Collectors.joining(","));
        return "{\"name\":\"" + name + "\",\"checkpointIds\":[" + quoted + "]}";
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder postRoute(UUID complex, String content) {
        return post("/api/complexes/" + complex + "/patrol-routes")
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON).content(content);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder getRoute(UUID complex, String suffix) {
        return get("/api/complexes/" + complex + "/patrol-routes" + suffix)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN))).header("Authorization", "Bearer " + TOKEN);
    }

    @Test void createsOrderedRoutesAndListsOnlyAuthorizedComplex() throws Exception {
        UUID complex = UUID.randomUUID(), other = UUID.randomUUID();
        admin(complex); admin(other);
        var a = point(complex, "A"); var c = point(complex, "C"); var d = point(complex, "D");
        var foreign = point(other, "Other");
        mvc.perform(getRoute(complex, "")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(postRoute(complex, body(" North   Gate ", a.id, c.id, d.id)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("North Gate"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.createdBy").value(ACTOR.toString()))
                .andExpect(jsonPath("$.checkpoints[0].checkpointId").value(a.id.toString()))
                .andExpect(jsonPath("$.checkpoints[1].position").value(2))
                .andExpect(jsonPath("$.checkpoints[2].name").value("D"));
        UUID route = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        assertThat(jdbc.queryForList("select checkpoint_id from route_checkpoints where route_id=? order by position", UUID.class, route))
                .containsExactly(a.id, c.id, d.id);
        mvc.perform(postRoute(complex, body("South Gate", a.id))).andExpect(status().isCreated());
        mvc.perform(postRoute(other, body("North Gate", foreign.id))).andExpect(status().isCreated());
        mvc.perform(getRoute(complex, "")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("South Gate"))
                .andExpect(jsonPath("$[1].name").value("North Gate"));
        mvc.perform(getRoute(complex, "/" + route)).andExpect(status().isOk())
                .andExpect(jsonPath("$.checkpoints[2].position").value(3));
        mvc.perform(getRoute(other, "/" + route)).andExpect(status().isNotFound());
        mvc.perform(getRoute(other, "/" + UUID.randomUUID())).andExpect(status().isNotFound());
        jdbc.update("update checkpoints set active=false where id=?", a.id);
        assertThat(jdbc.queryForObject("select count(*) from route_checkpoints where route_id=?", Integer.class, route)).isEqualTo(3);
        mvc.perform(getRoute(complex, "/" + route)).andExpect(status().isOk())
                .andExpect(jsonPath("$.checkpoints[0].checkpointId").value(a.id.toString()));
    }

    @Test void rejectsInvalidBodiesAndLeavesNoRoute() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex); UUID id = point(complex, "Valid").id;
        String[] invalid = {
                "{}", "{\"name\":\" \",\"checkpointIds\":[\"" + id + "\"]}",
                body("x".repeat(121), id), "{\"name\":\"x\",\"description\":\"" + "d".repeat(501) + "\",\"checkpointIds\":[\"" + id + "\"]}",
                "{\"name\":\"x\"}", "{\"name\":\"x\",\"checkpointIds\":[]}",
                "{\"name\":\"x\",\"checkpointIds\":[null]}", body("x", id, id),
                "{\"name\":\"x\",\"checkpointIds\":[\"" + id + "\"],\"extra\":1}",
                "{\"name\":12,\"checkpointIds\":[\"" + id + "\"]}",
                "{\"name\":\"x\",\"checkpointIds\":\"bad\"}",
                "{\"name\":\"x\",\"checkpointIds\":[\"not-uuid\"]}", "{"};
        for (String invalidBody : invalid) mvc.perform(postRoute(complex, invalidBody)).andExpect(status().isBadRequest());
        assertThat(routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex)).isEmpty();
    }

    @Test void rejectsForeignMissingAndInactivePointsAtomically() throws Exception {
        UUID complex = UUID.randomUUID(), other = UUID.randomUUID(); admin(complex);
        UUID valid = point(complex, "Valid").id, foreign = point(other, "Foreign").id;
        mvc.perform(postRoute(complex, body("Missing", valid, UUID.randomUUID()))).andExpect(status().isNotFound());
        mvc.perform(postRoute(complex, body("Foreign", valid, foreign))).andExpect(status().isNotFound());
        transactions.executeWithoutResult(status -> {
            Checkpoint checkpoint = checkpoints.findById(valid).orElseThrow();
            checkpoint.active = false;
            checkpoints.flush();
        });
        mvc.perform(postRoute(complex, body("Inactive", valid))).andExpect(status().isConflict());
        assertThat(routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from route_checkpoints where complex_id=?", Integer.class, complex)).isZero();
    }

    @Test void rejectsDuplicateNormalizedNamesAndEnforcesDatabaseTenantConstraints() throws Exception {
        UUID complex = UUID.randomUUID(), other = UUID.randomUUID(); admin(complex); admin(other);
        UUID a = point(complex, "A").id, c = point(complex, "C").id, b = point(other, "B").id;
        mvc.perform(postRoute(complex, body("North Gate", a))).andExpect(status().isCreated());
        mvc.perform(postRoute(complex, body("  NORTH   GATE  ", a))).andExpect(status().isConflict());
        mvc.perform(postRoute(other, body("North Gate", b))).andExpect(status().isCreated());
        UUID route = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        assertThatThrownBy(() -> jdbc.update("insert into route_checkpoints(route_id, checkpoint_id, complex_id, position) values(?,?,?,?)", route, b, complex, 2))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into route_checkpoints(route_id, checkpoint_id, complex_id, position) values(?,?,?,?)", route, a, other, 2))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into route_checkpoints(route_id, checkpoint_id, complex_id, position) values(?,?,?,?)", route, a, complex, 2))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into route_checkpoints(route_id, checkpoint_id, complex_id, position) values(?,?,?,?)", route, a, complex, 1))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into route_checkpoints(route_id, checkpoint_id, complex_id, position) values(?,?,?,?)", route, c, complex, 1))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into route_checkpoints(route_id, checkpoint_id, complex_id, position) values(?,?,?,?)", UUID.randomUUID(), c, complex, 2))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into route_checkpoints(route_id, checkpoint_id, complex_id, position) values(?,?,?,?)", route, UUID.randomUUID(), complex, 2))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into route_checkpoints(route_id, checkpoint_id, complex_id, position) values(?,?,?,?)", route, a, complex, 0))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into patrol_routes(id,complex_id,name,active,created_at,created_by) values(?,?,?,true,now(),?)", UUID.randomUUID(), complex, "\t\t", ACTOR))
                .isInstanceOf(DataAccessException.class);
    }

    @Test void authorizationPrecedesBadBodyAndScopesAllMethods() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        when(authorization.requireAdmin(complex, "Bearer " + TOKEN))
                .thenThrow(new CheckpointApiException(HttpStatus.FORBIDDEN, "Acceso denegado"));
        mvc.perform(postRoute(complex, "{")).andExpect(status().isForbidden());
        mvc.perform(getRoute(complex, "")).andExpect(status().isForbidden());
        mvc.perform(getRoute(complex, "/" + UUID.randomUUID())).andExpect(status().isForbidden());
        mvc.perform(post("/api/complexes/" + complex + "/patrol-routes")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        when(jwtDecoder.decode("malformed")).thenThrow(new org.springframework.security.oauth2.jwt.BadJwtException("Invalid token"));
        mvc.perform(get("/api/complexes/" + complex + "/patrol-routes")
                .header("Authorization", "Bearer malformed"))
                .andExpect(status().isUnauthorized());
    }

    @Test void residentGuardMissingMembershipAndAdminOfAnotherComplexCannotReadOrCreate() throws Exception {
        UUID complex = UUID.randomUUID();
        for (String role : List.of("resident", "guard", "without-membership", "admin-of-another-complex")) {
            String token = role + "-token";
            when(jwtDecoder.decode(token)).thenReturn(org.springframework.security.oauth2.jwt.Jwt.withTokenValue(token)
                    .header("alg", "none").claim("sub", role).build());
            when(authorization.requireAdmin(complex, "Bearer " + token))
                    .thenThrow(new CheckpointApiException(HttpStatus.FORBIDDEN, "Acceso denegado"));
            mvc.perform(get("/api/complexes/" + complex + "/patrol-routes")
                    .with(jwt().jwt(j -> j.tokenValue(token))).header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/complexes/" + complex + "/patrol-routes")
                    .with(jwt().jwt(j -> j.tokenValue(token))).header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        assertThat(routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex)).isEmpty();
    }

    @Test void concurrentSameNameHasOneWinner() throws Exception {
        UUID complex = UUID.randomUUID(), first = point(complex, "A").id, second = point(complex, "B").id;
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var tasks = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                ready.countDown(); start.await();
                try { store.create(complex, request(i == 0 ? "North Gate" : " NORTH   GATE ", i == 0 ? first : second), ACTOR); return true; }
                catch (DataAccessException ex) { return false; }
            })).toList();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue(); start.countDown();
            assertThat(tasks.get(0).get(15, TimeUnit.SECONDS) ^ tasks.get(1).get(15, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex)).hasSize(1);
    }

    @Test void concurrentDeactivationWinsBeforeCreateChecksActive() throws Exception {
        UUID complex = UUID.randomUUID(), point = point(complex, "A").id;
        CountDownLatch locked = new CountDownLatch(1), release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var disable = pool.submit(() -> transactions.executeWithoutResult(status -> {
                Checkpoint checkpoint = checkpoints.findLockedByIdAndComplexId(point, complex).orElseThrow();
                checkpoint.active = false; checkpoints.flush(); locked.countDown();
                try { if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out"); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
            }));
            assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
            CountDownLatch attempting = new CountDownLatch(1);
            var create = pool.submit(() -> {
                attempting.countDown();
                try { store.create(complex, request("Route", point), ACTOR); return false; }
                catch (CheckpointApiException ex) { return ex.status() == HttpStatus.CONFLICT; }
            });
            assertThat(attempting.await(5, TimeUnit.SECONDS)).isTrue();
            awaitCheckpointLock();
            release.countDown(); disable.get(15, TimeUnit.SECONDS);
            assertThat(create.get(15, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex)).isEmpty();
    }

    @Test void creationHoldingCheckpointLockCompletesBeforeConcurrentPatch() throws Exception {
        UUID complex = UUID.randomUUID();
        UUID point = checkpointStore.create(complex, "A", null, null, "EEFF0011", ACTOR).checkpointId();
        CountDownLatch created = new CountDownLatch(1), release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var create = pool.submit(() -> transactions.executeWithoutResult(status -> {
                store.create(complex, request("Route", point), ACTOR);
                created.countDown();
                try { if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out"); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
            }));
            assertThat(created.await(5, TimeUnit.SECONDS)).isTrue();
            var disable = pool.submit(() -> checkpointStore.patch(complex, point, false, null,
                    false, null, false, null, true, false));
            awaitCheckpointLock();
            release.countDown(); create.get(15, TimeUnit.SECONDS); disable.get(15, TimeUnit.SECONDS);
        }
        assertThat(checkpoints.findById(point).orElseThrow().active).isFalse();
        UUID route = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        assertThat(jdbc.queryForObject("select count(*) from route_checkpoints where route_id=? and checkpoint_id=?", Integer.class, route, point))
                .isEqualTo(1);
    }

    @Test void updatesRouteAndDeactivatesRoute() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        var p1 = point(complex, "P1"); var p2 = point(complex, "P2"); var p3 = point(complex, "P3");
        mvc.perform(postRoute(complex, body("Original Route", p1.id, p2.id))).andExpect(status().isCreated());
        UUID routeId = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;

        // Update route name and checkpoints
        String updateBody = "{\"name\":\"Updated Route\",\"description\":\"Updated Desc\",\"active\":true,\"checkpointIds\":[\""
                + p2.id + "\",\"" + p3.id + "\"]}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Route"))
                .andExpect(jsonPath("$.description").value("Updated Desc"))
                .andExpect(jsonPath("$.checkpoints[0].checkpointId").value(p2.id.toString()))
                .andExpect(jsonPath("$.checkpoints[1].checkpointId").value(p3.id.toString()));

        // Deactivate route via PATCH
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        assertThat(routes.findById(routeId).orElseThrow().active).isFalse();

        // Delete route via DELETE
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNoContent());

        assertThat(routes.findById(routeId)).isPresent();
        assertThat(routes.findById(routeId).orElseThrow().active).isFalse();
        assertThat(routes.findById(routeId).orElseThrow().archived).isTrue();
        mvc.perform(getRoute(complex, ""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void createsRouteWithSchedulesAndListsThem() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        var p1 = point(complex, "Sched-A"); var p2 = point(complex, "Sched-B");
        String bodyWithSchedules = "{\"name\":\"Scheduled Route\",\"checkpointIds\":[\"" + p1.id + "\",\"" + p2.id + "\"],"
                + "\"schedules\":[{\"time\":\"08:00\",\"days\":[1,2,3]},{\"time\":\"20:00\",\"days\":[5,6]}]}";
        mvc.perform(postRoute(complex, bodyWithSchedules))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.schedules.length()").value(2))
                .andExpect(jsonPath("$.schedules[0].time").value("08:00"))
                .andExpect(jsonPath("$.schedules[0].days.length()").value(3))
                .andExpect(jsonPath("$.schedules[1].time").value("20:00"))
                .andExpect(jsonPath("$.schedules[1].days.length()").value(2));
        UUID routeId = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        assertThat(scheduleRepo.findByRouteId(routeId)).hasSize(2);
        mvc.perform(getRoute(complex, "/" + routeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schedules.length()").value(2));
        mvc.perform(getRoute(complex, ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].schedules.length()").value(2));
    }

    @Test void updateRouteReplacesSchedules() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        var p1 = point(complex, "Upd-A"); var p2 = point(complex, "Upd-B");
        String createBody = "{\"name\":\"Route To Update\",\"checkpointIds\":[\"" + p1.id + "\"],"
                + "\"schedules\":[{\"time\":\"07:00\",\"days\":[1,2]}]}";
        mvc.perform(postRoute(complex, createBody)).andExpect(status().isCreated());
        UUID routeId = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        assertThat(scheduleRepo.findByRouteId(routeId)).hasSize(1);

        // Update: replace schedule with 3 new ones
        String updateBody = "{\"name\":\"Route Updated\",\"checkpointIds\":[\"" + p1.id + "\",\"" + p2.id + "\"],"
                + "\"schedules\":[{\"time\":\"09:00\",\"days\":[3]},{\"time\":\"14:00\",\"days\":[4,5]},{\"time\":\"22:30\",\"days\":[6,7]}]}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schedules.length()").value(3));
        assertThat(scheduleRepo.findByRouteId(routeId)).hasSize(3);

        // Update again with no schedules: old ones must be removed
        String noScheduleBody = "{\"name\":\"Route No Schedule\",\"checkpointIds\":[\"" + p1.id
                + "\"],\"schedules\":[]}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(noScheduleBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schedules.length()").value(0));
        assertThat(scheduleRepo.findByRouteId(routeId)).isEmpty();
    }

    @Test void editWithOpenOccurrenceIsRejectedWithoutChangingRoute() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        var point = point(complex, "Open occurrence point");
        mvc.perform(postRoute(complex, body("Protected route", point.id)))
                .andExpect(status().isCreated());
        UUID routeId = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        Instant now = Instant.now();
        Instant scheduledAt = now.plusSeconds(300);
        jdbc.update("insert into patrol_occurrences(id,complex_id,route_id,route_name_snapshot,scheduled_at,"
                        + "earliest_start_at,deadline_at,created_at,created_by) values (?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(), complex, routeId, "Protected route",
                java.sql.Timestamp.from(scheduledAt), java.sql.Timestamp.from(scheduledAt.minusSeconds(600)),
                java.sql.Timestamp.from(scheduledAt.plusSeconds(10800)), java.sql.Timestamp.from(now), ACTOR);

        String updateBody = "{\"name\":\"Changed route\",\"checkpointIds\":[\"" + point.id + "\"]}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTE_HAS_OPEN_OCCURRENCE"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("disponible")));

        assertThat(routes.findById(routeId).orElseThrow().name).isEqualTo("Protected route");
    }

    @Test void failedOccurrenceReconciliationRollsBackRouteAndScheduleChanges() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        var point = point(complex, "Atomic update point");
        mvc.perform(postRoute(complex, body("Original route", point.id)))
                .andExpect(status().isCreated());
        UUID routeId = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;

        String invalidScheduleBody = "{\"name\":\"Must roll back\",\"checkpointIds\":[\"" + point.id + "\"],"
                + "\"schedules\":[{\"time\":\"23:59\",\"days\":[1]},"
                + "{\"time\":\"23:59\",\"days\":[1]}]}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(invalidScheduleBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SCHEDULE"));

        assertThat(routes.findById(routeId).orElseThrow().name).isEqualTo("Original route");
        assertThat(scheduleRepo.findByRouteId(routeId)).isEmpty();
    }

    @Test void deleteRouteArchivesRouteAndPreservesSchedules() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        var p1 = point(complex, "Del-A");
        String bodyWithSchedules = "{\"name\":\"Route To Delete\",\"checkpointIds\":[\"" + p1.id + "\"],"
                + "\"schedules\":[{\"time\":\"06:00\",\"days\":[1]},{\"time\":\"18:00\",\"days\":[2,3]}]}";
        mvc.perform(postRoute(complex, bodyWithSchedules)).andExpect(status().isCreated());
        UUID routeId = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        assertThat(scheduleRepo.findByRouteId(routeId)).hasSize(2);

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNoContent());

        assertThat(routes.findById(routeId)).isPresent();
        assertThat(routes.findById(routeId).orElseThrow().active).isFalse();
        assertThat(routes.findById(routeId).orElseThrow().archived).isTrue();
        assertThat(scheduleRepo.findByRouteId(routeId)).hasSize(2);
    }

    @Test void deleteWithOpenOccurrenceIsRejectedWithoutArchivingRoute() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        var point = point(complex, "Delete protected point");
        mvc.perform(postRoute(complex, body("Protected delete route", point.id)))
                .andExpect(status().isCreated());
        UUID routeId = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        Instant now = Instant.now();
        Instant scheduledAt = now.plusSeconds(300);
        jdbc.update("insert into patrol_occurrences(id,complex_id,route_id,route_name_snapshot,scheduled_at,"
                        + "earliest_start_at,deadline_at,created_at,created_by) values (?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(), complex, routeId, "Protected delete route",
                java.sql.Timestamp.from(scheduledAt), java.sql.Timestamp.from(scheduledAt.minusSeconds(600)),
                java.sql.Timestamp.from(scheduledAt.plusSeconds(10800)), java.sql.Timestamp.from(now), ACTOR);

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/complexes/" + complex + "/patrol-routes/" + routeId)
                .with(jwt().jwt(j -> j.tokenValue(TOKEN)))
                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTE_HAS_OPEN_OCCURRENCE"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("eliminar")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("disponible")));

        var unchanged = routes.findById(routeId).orElseThrow();
        assertThat(unchanged.active).isTrue();
        assertThat(unchanged.archived).isFalse();
    }

    @Test void createRouteWithEmptyScheduleListReturnsNoSchedules() throws Exception {
        UUID complex = UUID.randomUUID(); admin(complex);
        var p1 = point(complex, "Empty-Sched");
        String bodyEmptySchedules = "{\"name\":\"Route Empty Sched\",\"checkpointIds\":[\"" + p1.id + "\"],"
                + "\"schedules\":[]}";
        mvc.perform(postRoute(complex, bodyEmptySchedules))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.schedules.length()").value(0));
        UUID routeId = routes.findByComplexIdOrderByCreatedAtDescIdDesc(complex).getFirst().id;
        assertThat(scheduleRepo.findByRouteId(routeId)).isEmpty();
    }

    private void awaitCheckpointLock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("select count(*) from pg_stat_activity where wait_event_type='Lock' and query like '%checkpoints%'", Integer.class);
            if (waiting != null && waiting > 0) return;
            Thread.sleep(20);
        }
        throw new AssertionError("No transaction waited for the checkpoint lock");
    }
}
