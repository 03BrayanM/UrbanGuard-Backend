package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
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
    void onlyResidentOfRequestedComplexIsAuthorized() throws Exception {
        for (MembershipRole role : List.of(MembershipRole.ADMIN, MembershipRole.GUARD)) {
            ResidentialComplex complex = complexWithRole(role);
            mvc.perform(request(complex.getId(), "Ana", 1, TODAY)).andExpect(status().isForbidden());
            invitations.deleteAll();
            memberships.deleteAll();
            complexes.deleteAll();
        }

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
                Integer.class)).isEqualTo(9);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE tablename='visitor_invitations' "
                + "AND indexname='ix_visitor_invitations_complex_creator_created'", Integer.class)).isEqualTo(1);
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
