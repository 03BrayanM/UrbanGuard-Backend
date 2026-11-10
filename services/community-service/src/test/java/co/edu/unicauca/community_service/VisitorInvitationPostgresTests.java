package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.VisitorInvitation;
import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import co.edu.unicauca.community_service.service.VisitorInvitationTokenCipher;
import co.edu.unicauca.community_service.service.VisitorInvitationTokenHasher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
@Import(VisitorInvitationPostgresTests.FixedClockConfig.class)
class VisitorInvitationPostgresTests {
    private static final UUID USER = UUID.fromString("31d34ce4-ad99-4d8d-b1fb-350d329c5032");
    private static final UUID ADMIN_USER = UUID.fromString("85d618b4-f55f-441d-a3dd-4902bf226d73");
    private static final UUID OTHER_ADMIN = UUID.fromString("5f029197-363b-4b42-8b7c-8c1947593943");
    private static final String TOKEN = "visitor-invitation-jwt";
    private static final Instant NOW = Instant.parse("2026-10-01T15:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 1);
    private static final String TEST_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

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
        registry.add("JOIN_CODE_HMAC_SECRET", () -> TEST_KEY);
        registry.add("VISITOR_TOKEN_ENCRYPTION_KEY", () -> TEST_KEY);
        registry.add("VISITOR_TOKEN_ENCRYPTION_KEY_VERSION", () -> "1");
        registry.add("VISITOR_INVITATION_ZONE_ID", ZONE::getId);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ResidentialComplexRepository complexes;
    @Autowired MembershipRepository memberships;
    @Autowired VisitorInvitationRepository invitations;
    @Autowired VisitorInvitationTokenCipher cipher;
    @Autowired VisitorInvitationTokenHasher hasher;
    @Autowired JdbcTemplate jdbc;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identity;

    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        invitations.deleteAll();
        memberships.deleteAll();
        complexes.deleteAll();
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256").subject("auth0|visitor-resident")
                .audience(List.of("urbanguard-test"))
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());
        when(identity.currentUserId(TOKEN)).thenReturn(USER);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME)).addAppender(logs);
    }

    @AfterEach
    void detachLogger() {
        ((Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME)).detachAppender(logs);
    }

    @Test
    void residentCreatesTodayAndFutureInvitationsWithProtectedRecoverableTokens() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.RESIDENT);
        JsonNode today = create(complex.getId(), "Ana Visitante", 3, TODAY);
        JsonNode future = create(complex.getId(), "Luis Visitante", 1, TODAY.plusDays(5));

        assertThat(today.size()).isEqualTo(3);
        assertThat(future.size()).isEqualTo(3);
        assertThat(invitations.count()).isEqualTo(2);
        VisitorInvitation stored = invitations.findById(UUID.fromString(today.get("invitationId").asText()))
                .orElseThrow();
        String code = today.get("code").asText();
        assertThat(code).matches("[A-Za-z0-9_-]{22}");
        assertThat(stored.getCreatorUserId()).isEqualTo(USER);
        assertThat(stored.getComplex().getId()).isEqualTo(complex.getId());
        assertThat(stored.getVisitorName()).isEqualTo("Ana Visitante");
        assertThat(stored.getGuestCount()).isEqualTo(3);
        assertThat(stored.getVisitDate()).isEqualTo(TODAY);
        assertThat(stored.getStatus()).isEqualTo(VisitorInvitationStatus.ACTIVE);
        assertThat(stored.getUsedAt()).isNull();
        assertThat(stored.getTokenHash()).isEqualTo(hasher.hash(code)).hasSize(64).isNotEqualTo(code);
        assertThat(stored.getEncryptionIv()).hasSize(12);
        assertThat(stored.getEncryptionKeyVersion()).isEqualTo(1);
        assertThat(new String(stored.getEncryptedToken(), StandardCharsets.US_ASCII)).doesNotContain(code);
        assertThat(cipher.decrypt(stored.getId(), stored.getEncryptedToken(), stored.getEncryptionIv(),
                stored.getEncryptionKeyVersion())).isEqualTo(code);
        assertThatThrownBy(() -> cipher.decrypt(UUID.randomUUID(), stored.getEncryptedToken(),
                stored.getEncryptionIv(), stored.getEncryptionKeyVersion())).isInstanceOf(IllegalStateException.class);
        assertThat(invitations.findAll()).extracting(i -> Arrays.toString(i.getEncryptionIv())).doesNotHaveDuplicates();

        String allLogs = logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .reduce("", (left, right) -> left + "\n" + right);
        assertThat(allLogs).doesNotContain(code, stored.getTokenHash(), TEST_KEY,
                java.util.HexFormat.of().formatHex(stored.getEncryptedToken()));
    }

    @Test
    void adminCreatesWithAuthenticatedInternalUserId() throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                "Conjunto admin", "Calle 1", "Popayán", 10));
        memberships.save(new Membership(ADMIN_USER, complex, MembershipRole.ADMIN, null));
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN_USER);

        JsonNode created = create(complex.getId(), "Visita admin", 2, TODAY);

        VisitorInvitation stored = invitations.findById(UUID.fromString(created.get("invitationId").asText()))
                .orElseThrow();
        assertThat(stored.getCreatorUserId()).isEqualTo(ADMIN_USER).isNotEqualTo(USER);
        assertThat(stored.getComplex().getId()).isEqualTo(complex.getId());
        assertThat(stored.getStatus()).isEqualTo(VisitorInvitationStatus.ACTIVE);
        assertThat(stored.getUsedAt()).isNull();
        assertThat(cipher.decrypt(stored.getId(), stored.getEncryptedToken(), stored.getEncryptionIv(),
                stored.getEncryptionKeyVersion())).isEqualTo(created.get("code").asText());
        ResidentialComplex other = complexes.save(new ResidentialComplex(
                "Otro conjunto admin", "Calle 2", "Popayán", 10));
        mvc.perform(request(other.getId(), "Ana", 1, TODAY)).andExpect(status().isForbidden());
        assertThat(invitations.count()).isEqualTo(1);
    }

    @Test
    void onlyResidentOrAdminOfRequestedComplexIsAuthorized() throws Exception {
        ResidentialComplex guardComplex = complexWithRole(MembershipRole.GUARD);
        mvc.perform(request(guardComplex.getId(), "Ana", 1, TODAY)).andExpect(status().isForbidden());
        invitations.deleteAll();
        memberships.deleteAll();
        complexes.deleteAll();

        ResidentialComplex residentComplex = complexWithRole(MembershipRole.RESIDENT);
        ResidentialComplex other = complexes.save(new ResidentialComplex("Otro", "Calle 2", "Popayán", 20));
        mvc.perform(request(other.getId(), "Ana", 1, TODAY)).andExpect(status().isForbidden());
        memberships.deleteAll();
        mvc.perform(request(residentComplex.getId(), "Ana", 1, TODAY)).andExpect(status().isForbidden());
        mvc.perform(request(UUID.randomUUID(), "Ana", 1, TODAY)).andExpect(status().isNotFound());
        mvc.perform(post("/api/complexes/{complexId}/visitor-invitations", residentComplex.getId())
                .contentType("application/json").content(body("Ana", 1, TODAY)))
                .andExpect(status().isUnauthorized());
        assertThat(invitations.count()).isZero();
    }

    @Test
    void strictValidationRejectsInvalidAndForgedRequests() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.RESIDENT);
        for (String invalid : List.of(
                "{}",
                body(" ", 1, TODAY),
                body("Ana", 0, TODAY),
                body("Ana", -1, TODAY),
                body("Ana", 1, TODAY.minusDays(1)),
                "{\"visitorName\":\"Ana\",\"guestCount\":1.5,\"visitDate\":\"2026-10-01\"}",
                "{\"visitorName\":\"Ana\",\"guestCount\":\"2\",\"visitDate\":\"2026-10-01\"}",
                "{\"visitorName\":42,\"guestCount\":2,\"visitDate\":\"2026-10-01\"}",
                "{\"visitorName\":\"Ana\",\"guestCount\":1,\"visitDate\":\"2026-10-01\",\"creatorUserId\":\""
                        + UUID.randomUUID() + "\"}")) {
            mvc.perform(post("/api/complexes/{complexId}/visitor-invitations", complex.getId())
                    .header("Authorization", "Bearer " + TOKEN)
                    .contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/complexes/not-a-uuid/visitor-invitations")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json").content(body("Ana", 1, TODAY)))
                .andExpect(status().isBadRequest());
        assertThat(invitations.count()).isZero();
    }

    @Test
    void migrationEnforcesCryptographicAndLifecycleConstraintsAndHistoryIndex() {
        ResidentialComplex complex = complexWithRole(MembershipRole.RESIDENT);
        String sql = "INSERT INTO visitor_invitations(id,complex_id,creator_user_id,visitor_name,guest_count,"
                + "visit_date,token_hash,encrypted_token,encryption_iv,encryption_key_version,status,created_at,used_at) "
                + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)";
        byte[] iv = new byte[12];
        byte[] encrypted = new byte[] {1, 2, 3};
        jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "a".repeat(64), encrypted, iv, 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null);

        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "a".repeat(64), encrypted, filledIv(1), 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "b".repeat(64), encrypted, iv, 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "c".repeat(64), encrypted, new byte[11], 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "d".repeat(64), encrypted, filledIv(2), 1, "USED",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 0,
                java.sql.Date.valueOf(TODAY), "e".repeat(64), encrypted, filledIv(3), 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "   ", 1,
                java.sql.Date.valueOf(TODAY), "f".repeat(64), encrypted, filledIv(4), 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "g".repeat(63), encrypted, filledIv(5), 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "A".repeat(64), encrypted, filledIv(6), 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "1".repeat(64), encrypted, filledIv(7), 0, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "2".repeat(64), encrypted, filledIv(8), 1, "EXPIRED",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), complex.getId(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "3".repeat(64), encrypted, filledIv(9), 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), java.sql.Timestamp.from(NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), UUID.randomUUID(), USER, "Ana", 1,
                java.sql.Date.valueOf(TODAY), "4".repeat(64), encrypted, filledIv(10), 1, "ACTIVE",
                java.sql.Timestamp.from(NOW), null)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success = true",
                Integer.class)).isEqualTo(17);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE tablename='visitor_invitations' "
                + "AND indexname='ix_visitor_invitations_complex_creator_created'", Integer.class)).isEqualTo(1);
        String historyIndex = jdbc.queryForObject("SELECT indexdef FROM pg_indexes "
                + "WHERE tablename='visitor_invitations' "
                + "AND indexname='ix_visitor_invitations_complex_used_at_id'", String.class);
        assertThat(historyIndex).contains("complex_id", "used_at DESC", "id DESC", "WHERE", "USED");
    }

    @Test
    void listsOnlyOwnInvitationsInApprovedOrderWithDerivedStatusesAndNoSecrets() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.RESIDENT);
        Instant tied = Instant.parse("2026-10-01T14:00:00Z");
        UUID tieLow = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID tieHigh = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID newer = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID used = UUID.fromString("00000000-0000-0000-0000-000000000004");
        UUID active = UUID.fromString("00000000-0000-0000-0000-000000000005");
        UUID expired = UUID.fromString("00000000-0000-0000-0000-000000000006");
        Instant usedAt = Instant.parse("2026-10-01T14:30:00Z");

        insertInvitation(complex.getId(), USER, tieLow, "Tie bajo", TODAY.plusDays(5), tied,
                "ACTIVE", null, 21);
        insertInvitation(complex.getId(), USER, tieHigh, "Tie alto", TODAY.plusDays(5), tied,
                "ACTIVE", null, 22);
        insertInvitation(complex.getId(), USER, newer, "Más reciente", TODAY.plusDays(5),
                tied.plusSeconds(1), "ACTIVE", null, 23);
        insertInvitation(complex.getId(), USER, used, "Usada futura", TODAY.plusDays(10), tied,
                "USED", usedAt, 24);
        insertInvitation(complex.getId(), USER, active, "Hoy", TODAY, tied, "ACTIVE", null, 25);
        insertInvitation(complex.getId(), USER, expired, "Pasada", TODAY.minusDays(1), tied,
                "ACTIVE", null, 26);
        insertInvitation(complex.getId(), UUID.randomUUID(), UUID.randomUUID(), "Ajena",
                TODAY.plusDays(20), tied, "ACTIVE", null, 27);

        String body = mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store"))
                .andReturn().getResponse().getContentAsString();

        JsonNode list = mapper.readTree(body);
        assertThat(list.size()).isEqualTo(6);
        assertThat(ids(list)).containsExactly(used, newer, tieHigh, tieLow, active, expired);
        assertThat(list.get(0).get("status").asText()).isEqualTo("USED");
        assertThat(list.get(0).get("usedAt").asText()).isEqualTo(usedAt.toString());
        assertThat(list.get(1).get("status").asText()).isEqualTo("PROGRAMMED");
        assertThat(list.get(4).get("status").asText()).isEqualTo("ACTIVE");
        assertThat(list.get(5).get("status").asText()).isEqualTo("EXPIRED");
        for (JsonNode item : list) {
            assertThat(item.size()).isEqualTo(7);
            assertThat(item.has("invitationId")).isTrue();
            assertThat(item.has("visitorName")).isTrue();
            assertThat(item.has("guestCount")).isTrue();
            assertThat(item.has("visitDate")).isTrue();
            assertThat(item.has("status")).isTrue();
            assertThat(item.has("createdAt")).isTrue();
            assertThat(item.has("usedAt")).isTrue();
        }
        assertNoSecretFields(body);
    }

    @Test
    void adminListContainsOnlyOwnInvitationsAndResidentCannotSeeAdminInvitations() throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                "Historial compartido", "Calle 1", "Popayán", 10));
        memberships.save(new Membership(USER, complex, MembershipRole.RESIDENT, "1"));
        memberships.save(new Membership(ADMIN_USER, complex, MembershipRole.ADMIN, null));
        memberships.save(new Membership(OTHER_ADMIN, complex, MembershipRole.ADMIN, null));

        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN_USER);
        UUID own = UUID.fromString(create(complex.getId(), "Del admin", 1, TODAY)
                .get("invitationId").asText());
        when(identity.currentUserId(TOKEN)).thenReturn(OTHER_ADMIN);
        UUID otherAdmin = UUID.fromString(create(complex.getId(), "De otro admin", 1, TODAY)
                .get("invitationId").asText());
        when(identity.currentUserId(TOKEN)).thenReturn(USER);
        UUID resident = UUID.fromString(create(complex.getId(), "Del residente", 1, TODAY)
                .get("invitationId").asText());

        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN_USER);
        String adminList = mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .contains("no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(ids(mapper.readTree(adminList))).containsExactly(own);
        assertNoSecretFields(adminList);

        when(identity.currentUserId(TOKEN)).thenReturn(OTHER_ADMIN);
        String otherAdminList = mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(ids(mapper.readTree(otherAdminList))).containsExactly(otherAdmin);

        when(identity.currentUserId(TOKEN)).thenReturn(USER);
        String residentList = mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(ids(mapper.readTree(residentList))).containsExactly(resident);
    }

    @Test
    void adminDetailAndCodeRemainOwnScopedWithUniformErrorsAndNoStore() throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                "Consulta admin", "Calle 1", "Popayán", 10));
        memberships.save(new Membership(ADMIN_USER, complex, MembershipRole.ADMIN, null));
        memberships.save(new Membership(OTHER_ADMIN, complex, MembershipRole.ADMIN, null));
        memberships.save(new Membership(USER, complex, MembershipRole.RESIDENT, "1"));
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN_USER);
        JsonNode own = create(complex.getId(), "Activa admin", 1, TODAY);
        JsonNode used = create(complex.getId(), "Usada admin", 1, TODAY);
        JsonNode expired = create(complex.getId(), "Vencida admin", 1, TODAY);
        UUID ownId = UUID.fromString(own.get("invitationId").asText());
        UUID usedId = UUID.fromString(used.get("invitationId").asText());
        UUID expiredId = UUID.fromString(expired.get("invitationId").asText());
        when(identity.currentUserId(TOKEN)).thenReturn(USER);
        UUID residentId = UUID.fromString(create(complex.getId(), "Ajena", 1, TODAY)
                .get("invitationId").asText());
        when(identity.currentUserId(TOKEN)).thenReturn(OTHER_ADMIN);
        UUID otherAdminId = UUID.fromString(create(complex.getId(), "Ajena admin", 1, TODAY)
                .get("invitationId").asText());
        ResidentialComplex otherComplex = complexes.save(new ResidentialComplex(
                "Otro conjunto de consulta", "Calle 2", "Popayán", 10));
        memberships.save(new Membership(ADMIN_USER, otherComplex, MembershipRole.ADMIN, null));
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN_USER);

        String detail = mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}",
                        complex.getId(), ownId).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .contains("no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(detail).get("invitationId").asText()).isEqualTo(ownId.toString());
        assertNoSecretFields(detail);
        String recovered = mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                        complex.getId(), ownId).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .contains("no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(recovered).get("code").asText()).isEqualTo(own.get("code").asText());

        for (UUID hidden : List.of(residentId, otherAdminId, UUID.randomUUID())) {
            for (String suffix : List.of("", "/code")) {
                mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}" + suffix,
                                complex.getId(), hidden).header("Authorization", "Bearer " + TOKEN))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.message").value("Invitación no encontrada"))
                        .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                                .contains("no-store"));
            }
        }
        for (String suffix : List.of("", "/code")) {
            mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}" + suffix,
                            otherComplex.getId(), ownId).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Invitación no encontrada"));
        }
        when(identity.currentUserId(TOKEN)).thenReturn(USER);
        for (String suffix : List.of("", "/code")) {
            mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}" + suffix,
                            complex.getId(), ownId).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Invitación no encontrada"));
        }
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN_USER);

        jdbc.update("UPDATE visitor_invitations SET status='USED', used_at=? WHERE id=?",
                java.sql.Timestamp.from(NOW), usedId);
        jdbc.update("UPDATE visitor_invitations SET visit_date=? WHERE id=?",
                java.sql.Date.valueOf(TODAY.minusDays(1)), expiredId);
        for (UUID unavailable : List.of(usedId, expiredId)) {
            mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                            complex.getId(), unavailable).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isGone())
                    .andExpect(jsonPath("$.message")
                            .value("El código de la invitación ya no está disponible."))
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                            .contains("no-store"));
        }
    }

    @Test
    void listEnforcesJwtMembershipRequestedComplexAndSupportsEmptyHistory() throws Exception {
        ResidentialComplex guardComplex = complexWithRole(MembershipRole.GUARD);
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", guardComplex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
        memberships.deleteAll();
        complexes.deleteAll();

        ResidentialComplex resident = complexWithRole(MembershipRole.RESIDENT);
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", resident.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(mapper.readTree(
                        result.getResponse().getContentAsString()).size()).isZero());

        ResidentialComplex other = complexes.save(new ResidentialComplex("Otro " + UUID.randomUUID(),
                "Calle 2", "Popayán", 5));
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", other.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
        memberships.deleteAll();
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", resident.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations", resident.getId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void detailReturnsExactMetadataAndUsesUniformNotFoundForForeignResources() throws Exception {
        ResidentialComplex first = complexWithRole(MembershipRole.RESIDENT);
        ResidentialComplex second = complexes.save(new ResidentialComplex(
                "Segundo " + UUID.randomUUID(), "Calle 2", "Popayán", 10));
        memberships.save(new Membership(USER, second, MembershipRole.RESIDENT, "2"));
        UUID own = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        insertInvitation(first.getId(), USER, own, "Propia", TODAY.plusDays(2), NOW,
                "ACTIVE", null, 31);
        insertInvitation(first.getId(), UUID.randomUUID(), foreign, "Ajena", TODAY, NOW,
                "ACTIVE", null, 32);

        String body = mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}",
                        first.getId(), own).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store"))
                .andReturn().getResponse().getContentAsString();
        JsonNode detail = mapper.readTree(body);
        assertThat(detail.size()).isEqualTo(7);
        assertThat(detail.get("invitationId").asText()).isEqualTo(own.toString());
        assertThat(detail.get("visitorName").asText()).isEqualTo("Propia");
        assertThat(detail.get("status").asText()).isEqualTo("PROGRAMMED");
        assertNoSecretFields(body);

        for (UUID hidden : List.of(foreign, UUID.randomUUID())) {
            mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}",
                            first.getId(), hidden).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Invitación no encontrada"));
        }
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}",
                        second.getId(), own).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Invitación no encontrada"));

        memberships.deleteAll();
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}",
                        first.getId(), own).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
    }

    @Test
    void codeEndpointRecoversOriginalForProgrammedAndActiveAndRejectsUsedAndExpired() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.RESIDENT);
        JsonNode active = create(complex.getId(), "Activa", 1, TODAY);
        JsonNode programmed = create(complex.getId(), "Programada", 1, TODAY.plusDays(2));

        for (JsonNode invitation : List.of(active, programmed)) {
            UUID id = UUID.fromString(invitation.get("invitationId").asText());
            String expectedCode = invitation.get("code").asText();
            String response = mvc.perform(get(
                            "/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                            complex.getId(), id).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                            .contains("no-store"))
                    .andReturn().getResponse().getContentAsString();
            JsonNode code = mapper.readTree(response);
            assertThat(code.size()).isEqualTo(1);
            assertThat(code.get("code").asText()).isEqualTo(expectedCode);
        }

        UUID activeId = UUID.fromString(active.get("invitationId").asText());
        UUID programmedId = UUID.fromString(programmed.get("invitationId").asText());
        jdbc.update("UPDATE visitor_invitations SET status='USED', used_at=? WHERE id=?",
                java.sql.Timestamp.from(NOW), activeId);
        jdbc.update("UPDATE visitor_invitations SET visit_date=? WHERE id=?",
                java.sql.Date.valueOf(TODAY.minusDays(1)), programmedId);
        for (UUID unavailable : List.of(activeId, programmedId)) {
            mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                            complex.getId(), unavailable).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isGone())
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                            .contains("no-store"))
                    .andExpect(jsonPath("$.message")
                            .value("El código de la invitación ya no está disponible."));
        }

        String allLogs = logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .reduce("", (left, right) -> left + "\n" + right);
        assertThat(allLogs).doesNotContain(active.get("code").asText(), programmed.get("code").asText());
    }

    @Test
    void codeEndpointEnforcesJwtOwnershipAndComplexIsolation() throws Exception {
        ResidentialComplex first = complexWithRole(MembershipRole.RESIDENT);
        ResidentialComplex second = complexes.save(new ResidentialComplex(
                "Segundo " + UUID.randomUUID(), "Calle 2", "Popayán", 10));
        memberships.save(new Membership(USER, second, MembershipRole.RESIDENT, "2"));
        UUID own = UUID.fromString(create(first.getId(), "Propia", 1, TODAY)
                .get("invitationId").asText());
        UUID foreign = UUID.randomUUID();
        insertInvitation(first.getId(), UUID.randomUUID(), foreign, "Ajena", TODAY, NOW,
                "ACTIVE", null, 71);

        for (UUID hidden : List.of(foreign, UUID.randomUUID())) {
            mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                            first.getId(), hidden).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isNotFound())
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                            .contains("no-store"));
        }
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                        second.getId(), own).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .contains("no-store"));

        memberships.deleteAll();
        memberships.save(new Membership(USER, first, MembershipRole.GUARD, null));
        for (String suffix : List.of("", "/code")) {
            mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}" + suffix,
                            first.getId(), own).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isForbidden())
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                            .contains("no-store"));
        }
        memberships.deleteAll();
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                        first.getId(), own).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .contains("no-store"));
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                        first.getId(), own))
                .andExpect(status().isUnauthorized())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                        .contains("no-store"));
    }

    @Test
    void codeEndpointSanitizesAlteredAadCiphertextIvVersionAndHash() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.RESIDENT);
        JsonNode aad = create(complex.getId(), "AAD", 1, TODAY);
        JsonNode ciphertext = create(complex.getId(), "Ciphertext", 1, TODAY);
        JsonNode iv = create(complex.getId(), "IV", 1, TODAY);
        JsonNode version = create(complex.getId(), "Version", 1, TODAY);
        JsonNode hash = create(complex.getId(), "Hash", 1, TODAY);

        UUID originalAadId = UUID.fromString(aad.get("invitationId").asText());
        UUID alteredAadId = UUID.randomUUID();
        jdbc.update("UPDATE visitor_invitations SET id=? WHERE id=?", alteredAadId, originalAadId);
        UUID ciphertextId = UUID.fromString(ciphertext.get("invitationId").asText());
        byte[] alteredCiphertext = invitations.findById(ciphertextId).orElseThrow().getEncryptedToken();
        alteredCiphertext[0] ^= 1;
        jdbc.update("UPDATE visitor_invitations SET encrypted_token=? WHERE id=?",
                (Object) alteredCiphertext, ciphertextId);
        UUID ivId = UUID.fromString(iv.get("invitationId").asText());
        jdbc.update("UPDATE visitor_invitations SET encryption_iv=? WHERE id=?", (Object) filledIv(99), ivId);
        UUID versionId = UUID.fromString(version.get("invitationId").asText());
        jdbc.update("UPDATE visitor_invitations SET encryption_key_version=2 WHERE id=?", versionId);
        UUID hashId = UUID.fromString(hash.get("invitationId").asText());
        jdbc.update("UPDATE visitor_invitations SET token_hash=? WHERE id=?", "f".repeat(64), hashId);

        for (UUID corrupted : List.of(alteredAadId, ciphertextId, ivId, versionId, hashId)) {
            String error = mvc.perform(get(
                            "/api/complexes/{complexId}/visitor-invitations/{invitationId}/code",
                            complex.getId(), corrupted).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isInternalServerError())
                    .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control"))
                            .contains("no-store"))
                    .andExpect(jsonPath("$.message")
                            .value("No fue posible recuperar el código de la invitación"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(error).doesNotContain("AES", "GCM", "tag", "ciphertext", "hash", "IV", TEST_KEY);
        }

        String allLogs = logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .reduce("", (left, right) -> left + "\n" + right);
        for (JsonNode invitation : List.of(aad, ciphertext, iv, version, hash)) {
            assertThat(allLogs).doesNotContain(invitation.get("code").asText());
        }
        assertThat(allLogs).doesNotContain(TEST_KEY, "f".repeat(64),
                java.util.HexFormat.of().formatHex(alteredCiphertext));
    }

    @Test
    void guardConsumesTodayAndResidentHistoryReflectsUsedWithoutRecoverableCode() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.RESIDENT);
        JsonNode created = create(complex.getId(), "Ana", 3, TODAY);
        UUID invitationId = UUID.fromString(created.get("invitationId").asText());
        String code = created.get("code").asText();
        String cryptoBefore = storedCrypto(invitationId);
        memberships.deleteAll();
        memberships.save(new Membership(USER, complex, MembershipRole.GUARD, null));

        String json = mvc.perform(validationRequest(complex.getId(), code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invitationId").value(invitationId.toString()))
                .andExpect(jsonPath("$.visitorName").value("Ana"))
                .andExpect(jsonPath("$.guestCount").value(3))
                .andExpect(jsonPath("$.visitDate").value(TODAY.toString()))
                .andExpect(jsonPath("$.status").value("USED"))
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store"))
                .andReturn().getResponse().getContentAsString();
        assertNoSecretFields(json);
        Instant usedAt = Instant.parse(mapper.readTree(json).get("usedAt").asText());
        assertThat(usedAt).isEqualTo(NOW);
        assertThat(jdbc.queryForObject("SELECT status FROM visitor_invitations WHERE id=?", String.class,
                invitationId)).isEqualTo("USED");
        assertThat(jdbc.queryForObject("SELECT used_at FROM visitor_invitations WHERE id=?",
                java.sql.Timestamp.class, invitationId).toInstant()).isEqualTo(usedAt);
        assertThat(storedCrypto(invitationId)).isEqualTo(cryptoBefore);

        mvc.perform(validationRequest(complex.getId(), code))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("USED"))
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store"));
        assertThat(jdbc.queryForObject("SELECT used_at FROM visitor_invitations WHERE id=?",
                java.sql.Timestamp.class, invitationId).toInstant()).isEqualTo(usedAt);

        memberships.deleteAll();
        memberships.save(new Membership(USER, complex, MembershipRole.RESIDENT, "1"));
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}", complex.getId(), invitationId)
                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("USED"));
        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/{invitationId}/code", complex.getId(), invitationId)
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isGone());
    }

    @Test
    void validationRejectsExpiredFutureAndUsedWithoutChangingStoredUsage() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.GUARD);
        String expired = token(1);
        String future = token(2);
        String used = token(3);
        UUID expiredId = insertScannable(complex.getId(), expired, TODAY.minusDays(1), "ACTIVE", null, 71);
        UUID futureId = insertScannable(complex.getId(), future, TODAY.plusDays(1), "ACTIVE", null, 72);
        Instant originalUsage = NOW.minusSeconds(60);
        UUID usedId = insertScannable(complex.getId(), used, TODAY, "USED", originalUsage, 73);

        mvc.perform(validationRequest(complex.getId(), expired)).andExpect(status().isGone())
                .andExpect(jsonPath("$.reason").value("EXPIRED"));
        mvc.perform(validationRequest(complex.getId(), future)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("NOT_YET_VALID"));
        mvc.perform(validationRequest(complex.getId(), used)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("USED"));
        assertThat(jdbc.queryForObject("SELECT status FROM visitor_invitations WHERE id=?", String.class,
                expiredId)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT used_at FROM visitor_invitations WHERE id=?",
                java.sql.Timestamp.class, expiredId)).isNull();
        assertThat(jdbc.queryForObject("SELECT used_at FROM visitor_invitations WHERE id=?",
                java.sql.Timestamp.class, futureId)).isNull();
        assertThat(jdbc.queryForObject("SELECT used_at FROM visitor_invitations WHERE id=?",
                java.sql.Timestamp.class, usedId).toInstant()).isEqualTo(originalUsage);
    }

    @Test
    void validationEnforcesGuardMembershipAndUniformMissingOrForeignToken() throws Exception {
        ResidentialComplex guardComplex = complexWithRole(MembershipRole.GUARD);
        ResidentialComplex other = complexes.save(new ResidentialComplex(
                "Otro " + UUID.randomUUID(), "Calle 2", "Popayán", 10));
        String foreignCode = token(4);
        insertScannable(other.getId(), foreignCode, TODAY, "ACTIVE", null, 74);
        String missingResponse = mvc.perform(validationRequest(guardComplex.getId(), token(5)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("INVALID_TOKEN"))
                .andReturn().getResponse().getContentAsString();
        String foreignResponse = mvc.perform(validationRequest(guardComplex.getId(), foreignCode))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.reason").value("INVALID_TOKEN"))
                .andReturn().getResponse().getContentAsString();
        assertThat(foreignResponse).isEqualTo(missingResponse);
        mvc.perform(validationRequest(other.getId(), foreignCode)).andExpect(status().isForbidden());
        mvc.perform(validationRequest(UUID.randomUUID(), foreignCode)).andExpect(status().isNotFound());
        mvc.perform(post("/api/complexes/{complexId}/visitor-invitations/validation", guardComplex.getId())
                .contentType("application/json").content("{\"code\":\"" + foreignCode + "\"}"))
                .andExpect(status().isUnauthorized());

        memberships.deleteAll();
        mvc.perform(validationRequest(guardComplex.getId(), foreignCode)).andExpect(status().isForbidden());
        for (MembershipRole role : List.of(MembershipRole.RESIDENT, MembershipRole.ADMIN)) {
            memberships.save(new Membership(USER, guardComplex, role,
                    role == MembershipRole.RESIDENT ? "1" : null));
            mvc.perform(validationRequest(guardComplex.getId(), foreignCode)).andExpect(status().isForbidden());
            memberships.deleteAll();
        }
    }

    @Test
    void validationRejectsMalformedAndForgedBodies() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.GUARD);
        for (String body : List.of("{}", "{\"code\":12}", "{\"code\":null}",
                "{\"code\":\"abc\"}", "{\"code\":\"AAAAAAAAAAAAAAAAAAAAAB\"}",
                "{\"code\":\"AAAAAAAAAAAAAAAAAAAAAA=\"}",
                "{\"code\":\"AAAAAAAAAAAAAAAAAAAAAA\",\"role\":\"GUARD\"}")) {
            mvc.perform(validationBody(complex.getId(), body)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void simultaneousValidationsPermitExactlyOneConsumption() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.GUARD);
        String code = token(6);
        UUID invitationId = insertScannable(complex.getId(), code, TODAY, "ACTIVE", null, 76);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<org.springframework.mock.web.MockHttpServletResponse> attempt = () -> {
                ready.countDown();
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return mvc.perform(validationRequest(complex.getId(), code)).andReturn().getResponse();
            };
            Future<org.springframework.mock.web.MockHttpServletResponse> first = executor.submit(attempt);
            Future<org.springframework.mock.web.MockHttpServletResponse> second = executor.submit(attempt);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var responses = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
            assertThat(responses.stream().map(org.springframework.mock.web.MockHttpServletResponse::getStatus).toList())
                    .containsExactlyInAnyOrder(200, 409);
            var rejected = responses.stream().filter(response -> response.getStatus() == 409).findFirst().orElseThrow();
            assertThat(mapper.readTree(rejected.getContentAsString()).get("reason").asText()).isEqualTo("USED");
        }
        assertThat(jdbc.queryForObject("SELECT status FROM visitor_invitations WHERE id=?", String.class,
                invitationId)).isEqualTo("USED");
        assertThat(jdbc.queryForObject("SELECT used_at FROM visitor_invitations WHERE id=?",
                java.sql.Timestamp.class, invitationId)).isNotNull();
    }

    @Test
    void activeAdminWithoutRoleClaimReadsOnlyUsedInvitationsFromOwnComplex() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        ResidentialComplex other = complexes.save(new ResidentialComplex(
                "Otro " + UUID.randomUUID(), "Calle 2", "Popayán", 10));
        when(jwtDecoder.decode("admin-token")).thenReturn(Jwt.withTokenValue("admin-token")
                .header("alg", "RS256").subject("auth0|admin")
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());
        when(identity.currentUserId("admin-token")).thenReturn(USER);
        when(identity.findUser(USER)).thenReturn(java.util.Optional.of(new IdentityClient.UserDetails(
                "auth0|admin", null, " Ana ", " Pérez ", null, true, null, null)));
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000011");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000012");
        Instant entry = Instant.parse("2026-10-01T10:00:00Z");
        insertInvitation(complex.getId(), USER, first, "Usado 1", TODAY.plusDays(2), NOW.minusSeconds(60),
                "USED", entry, 31);
        insertInvitation(complex.getId(), USER, second, "Usado 2", TODAY, NOW.minusSeconds(60),
                "USED", entry, 32);
        insertInvitation(complex.getId(), USER, UUID.randomUUID(), "Futuro", TODAY.plusDays(2),
                NOW.minusSeconds(60), "ACTIVE", null, 33);
        insertInvitation(complex.getId(), USER, UUID.randomUUID(), "Pasado", TODAY.minusDays(2),
                NOW.minusSeconds(60), "ACTIVE", null, 34);
        insertInvitation(other.getId(), USER, UUID.randomUUID(), "Ajeno", TODAY,
                NOW.minusSeconds(60), "USED", entry, 35);

        String path = "/api/complexes/{complexId}/visitor-invitations/history";
        String json = mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].invitationId").value(second.toString()))
                .andExpect(jsonPath("$.content[1].invitationId").value(first.toString()))
                .andExpect(jsonPath("$.content[0].creatorName").value("Ana Pérez"))
                .andExpect(jsonPath("$.content[0].actualEntryAt").value(entry.toString()))
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(json).doesNotContain("visitDate", "unitId", "tokenHash", "creatorUserId", "Ajeno", "Futuro", "Pasado");
        org.mockito.Mockito.verify(identity, org.mockito.Mockito.times(1)).findUser(USER);

        mvc.perform(get(path, other.getId()).header("Authorization", "Bearer admin-token"))
                .andExpect(status().isForbidden());
        when(identity.currentUserId(TOKEN)).thenReturn(OTHER_ADMIN);
        mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
        mvc.perform(get(path, complex.getId())).andExpect(status().isUnauthorized());
    }

    @Test
    void adminHistoryFiltersByBogotaDayAndValidatesPagination() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        when(jwtDecoder.decode("admin-token")).thenReturn(Jwt.withTokenValue("admin-token")
                .header("alg", "RS256").subject("auth0|admin")
                .claim("https://urbanguard.com/rol", "ADMIN")
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());
        when(identity.currentUserId("admin-token")).thenReturn(USER);
        when(identity.findUser(USER)).thenReturn(java.util.Optional.empty());
        Instant start = Instant.parse("2026-10-01T05:00:00Z");
        Instant end = Instant.parse("2026-10-02T04:59:59.999999Z");
        insertInvitation(complex.getId(), USER, UUID.randomUUID(), "Inicio", TODAY, NOW.minusSeconds(60),
                "USED", start, 41);
        insertInvitation(complex.getId(), USER, UUID.randomUUID(), "Fin", TODAY, NOW.minusSeconds(60),
                "USED", end, 42);
        insertInvitation(complex.getId(), USER, UUID.randomUUID(), "Siguiente", TODAY, NOW.minusSeconds(60),
                "USED", end.plusNanos(1000), 43);
        String path = "/api/complexes/{complexId}/visitor-invitations/history";
        mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token")
                        .param("from", TODAY.toString()).param("to", TODAY.toString()).param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].creatorName").value("Usuario"))
                .andExpect(jsonPath("$.content.length()").value(1));
        mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token")
                        .param("to", TODAY.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token")
                        .param("from", TODAY.plusDays(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        for (String size : List.of("0", "101")) {
            mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token")
                            .param("size", size)).andExpect(status().isBadRequest());
        }
        mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token")
                        .param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token")
                        .param("from", TODAY.plusDays(1).toString()).param("to", TODAY.toString()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token")
                        .param("from", "not-a-date"))
                .andExpect(status().isBadRequest())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store"));
        mvc.perform(get(path, complex.getId()).header("Authorization", "Bearer admin-token")
                        .param("size", "100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));
    }

    @ParameterizedTest
    @CsvSource({"ADMIN, false", "RESIDENT, true", "GUARD, true"})
    void adminJwtCannotReadHistoryWithoutActiveAdminMembership(MembershipRole role, boolean active)
            throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                "Conjunto " + UUID.randomUUID(), "Calle 1", "Popayán", 10));
        Membership membership = new Membership(USER, complex, role, role == MembershipRole.RESIDENT ? "1" : null);
        membership.setActive(active);
        memberships.save(membership);
        insertInvitation(complex.getId(), USER, UUID.randomUUID(), "Ingreso registrado", TODAY, NOW,
                "USED", NOW, 42);
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256").subject("auth0|admin")
                .claim("https://urbanguard.com/rol", "ADMIN")
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());

        mvc.perform(get("/api/complexes/{complexId}/visitor-invitations/history", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.content").doesNotHaveJsonPath());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder validationRequest(
            UUID complexId, String code) {
        return validationBody(complexId, "{\"code\":\"" + code + "\"}");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder validationBody(
            UUID complexId, String body) {
        return post("/api/complexes/{complexId}/visitor-invitations/validation", complexId)
                .header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json").content(body);
    }

    private String token(int value) {
        byte[] bytes = new byte[16];
        Arrays.fill(bytes, (byte) value);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private UUID insertScannable(UUID complexId, String code, LocalDate date, String status,
            Instant usedAt, int seed) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO visitor_invitations(id,complex_id,creator_user_id,visitor_name,guest_count,
                    visit_date,token_hash,encrypted_token,encryption_iv,encryption_key_version,status,created_at,used_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, id, complexId, USER, "Ana", 2, java.sql.Date.valueOf(date), hasher.hash(code),
                new byte[] {(byte) seed}, filledIv(seed), 1, status,
                java.sql.Timestamp.from(NOW.minusSeconds(120)),
                usedAt == null ? null : java.sql.Timestamp.from(usedAt));
        return id;
    }

    private String storedCrypto(UUID invitationId) {
        return jdbc.queryForObject("""
                SELECT token_hash || ':' || encode(encrypted_token, 'hex') || ':' ||
                       encode(encryption_iv, 'hex') || ':' || encryption_key_version::text
                  FROM visitor_invitations WHERE id=?
                """, String.class, invitationId);
    }

    private JsonNode create(UUID complexId, String name, int count, LocalDate date) throws Exception {
        String json = mvc.perform(request(complexId, name, count, date))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.invitationId").isString())
                .andExpect(jsonPath("$.code").isString())
                .andExpect(jsonPath("$.visitDate").value(date.toString()))
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(json);
    }

    private List<UUID> ids(JsonNode list) {
        java.util.ArrayList<UUID> result = new java.util.ArrayList<>();
        for (JsonNode item : list) {
            result.add(UUID.fromString(item.get("invitationId").asText()));
        }
        return result;
    }

    private void assertNoSecretFields(String json) {
        assertThat(json).doesNotContain("code", "tokenHash", "encryptedToken", "encryptionIv",
                "encryptionKeyVersion", "creatorUserId", "complexId");
    }

    private void insertInvitation(UUID complexId, UUID creatorUserId, UUID invitationId,
            String visitorName, LocalDate visitDate, Instant createdAt, String status,
            Instant usedAt, int seed) {
        String compactId = invitationId.toString().replace("-", "");
        String tokenHash = (compactId + compactId).substring(0, 64);
        jdbc.update("""
                INSERT INTO visitor_invitations(
                    id,complex_id,creator_user_id,visitor_name,guest_count,visit_date,
                    token_hash,encrypted_token,encryption_iv,encryption_key_version,status,created_at,used_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                invitationId, complexId, creatorUserId, visitorName, 2, java.sql.Date.valueOf(visitDate),
                tokenHash, new byte[] {(byte) seed}, filledIv(seed), 1, status,
                java.sql.Timestamp.from(createdAt), usedAt == null ? null : java.sql.Timestamp.from(usedAt));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(
            UUID complexId, String name, int count, LocalDate date) {
        return post("/api/complexes/{complexId}/visitor-invitations", complexId)
                .header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json")
                .content(body(name, count, date));
    }

    private String body(String name, int count, LocalDate date) {
        return "{\"visitorName\":\"" + name + "\",\"guestCount\":" + count
                + ",\"visitDate\":\"" + date + "\"}";
    }

    private ResidentialComplex complexWithRole(MembershipRole role) {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                "Conjunto " + UUID.randomUUID(), "Calle 1", "Popayán", 10));
        String unit = role == MembershipRole.RESIDENT ? "1" : null;
        memberships.save(new Membership(USER, complex, role, unit));
        return complex;
    }

    private byte[] filledIv(int value) {
        byte[] iv = new byte[12];
        Arrays.fill(iv, (byte) value);
        return iv;
    }

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedVisitorInvitationClock() {
            return Clock.fixed(NOW, ZONE);
        }
    }
}
