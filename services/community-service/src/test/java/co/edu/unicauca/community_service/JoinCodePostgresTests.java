package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.JoinCode;
import co.edu.unicauca.community_service.entity.JoinCodeStatus;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.JoinCodeRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.service.JoinCodeGenerator;
import co.edu.unicauca.community_service.service.JoinCodeHasher;
import co.edu.unicauca.community_service.service.JoinCodeService;
import co.edu.unicauca.community_service.service.JoinCodeRotationTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("prototype")
class JoinCodePostgresTests {
    private static final UUID USER = UUID.fromString("a22a87c1-12cd-4795-8e67-4fb712c7a408");
    private static final String TOKEN = "join-code-original-jwt";
    private static final String TEST_SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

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
        registry.add("JOIN_CODE_HMAC_SECRET", () -> TEST_SECRET);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired ResidentialComplexRepository complexes;
    @Autowired MembershipRepository memberships;
    @Autowired JoinCodeRepository codes;
    @Autowired JoinCodeHasher hasher;
    @Autowired JoinCodeService service;
    @Autowired JoinCodeRotationTransaction rotation;
    @Autowired JdbcTemplate jdbc;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identity;
    @MockitoSpyBean JoinCodeGenerator generator;

    @BeforeEach
    void clean() {
        codes.deleteAll();
        memberships.deleteAll();
        complexes.deleteAll();
        org.mockito.Mockito.reset(jwtDecoder, identity, generator);
        Instant now = Instant.now();
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256").subject("auth0|join-admin")
                .audience(List.of("urbanguard-test"))
                .issuedAt(now).expiresAt(now.plusSeconds(300)).build());
        when(identity.currentUserId(TOKEN)).thenReturn(USER);
    }

    private ResidentialComplex complexWithRole(MembershipRole role) {
        ResidentialComplex complex = complexes.save(new ResidentialComplex("Conjunto", "Calle 1", "Popayán", 100));
        String unit = role == MembershipRole.RESIDENT ? "Apto 101" : null;
        memberships.save(new Membership(USER, complex, role, unit));
        return complex;
    }

    private JsonNode generate(UUID complexId) throws Exception {
        String body = mvc.perform(post("/api/complexes/{complexId}/join-codes", complexId)
                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(result -> assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(body);
    }

    @Test
    void adminGeneratesOnlyCodeAndExpiryWithProtectedPersistence() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        JsonNode response = generate(complex.getId());
        verify(identity).currentUserId(TOKEN);
        assertThat(response.size()).isEqualTo(2);
        String code = response.get("code").asText();
        assertThat(code).matches("[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{6}");
        assertThat(code).doesNotContainAnyWhitespaces();
        JoinCode stored = codes.findAll().getFirst();
        assertThat(stored.getCodeHash()).isEqualTo(hasher.hash(code)).hasSize(64).isNotEqualTo(code);
        assertThat(stored.getComplex().getId()).isEqualTo(complex.getId());
        assertThat(stored.getStatus()).isEqualTo(JoinCodeStatus.ACTIVE);
        assertThat(stored.getRevokedAt()).isNull();
        assertThat(Duration.between(stored.getCreatedAt(), stored.getExpiresAt())).isEqualTo(Duration.ofMinutes(30));
        assertThat(Instant.parse(response.get("expiresAt").asText())).isEqualTo(stored.getExpiresAt());
        assertThat(stored.isValidAt(stored.getExpiresAt().minusNanos(1))).isTrue();
        assertThat(stored.isValidAt(stored.getExpiresAt())).isFalse();
        assertThat(stored.isValidAt(stored.getExpiresAt().plusSeconds(1))).isFalse();
    }

    @Test
    void rejectsNonAdminMissingMembershipUnknownComplexAndMissingJwt() throws Exception {
        ResidentialComplex residentComplex = complexWithRole(MembershipRole.RESIDENT);
        mvc.perform(post("/api/complexes/{complexId}/join-codes", residentComplex.getId())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isForbidden());
        memberships.deleteAll();
        memberships.save(new Membership(USER, residentComplex, MembershipRole.GUARD, null));
        mvc.perform(post("/api/complexes/{complexId}/join-codes", residentComplex.getId())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isForbidden());
        memberships.deleteAll();
        mvc.perform(post("/api/complexes/{complexId}/join-codes", residentComplex.getId())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isForbidden());
        mvc.perform(post("/api/complexes/{complexId}/join-codes", UUID.randomUUID())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isNotFound());
        mvc.perform(post("/api/complexes/{complexId}/join-codes", residentComplex.getId()))
                .andExpect(status().isUnauthorized());
        assertThat(codes.count()).isZero();
    }

    @Test
    void adminOfAnotherComplexCannotGenerateHere() throws Exception {
        ResidentialComplex administered = complexWithRole(MembershipRole.ADMIN);
        ResidentialComplex other = complexes.save(new ResidentialComplex("Otro", "Calle 2", "Popayán", 50));
        assertThat(memberships.findByUserIdAndComplex_Id(USER, administered.getId())).isPresent();
        mvc.perform(post("/api/complexes/{complexId}/join-codes", other.getId())
                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
        assertThat(codes.count()).isZero();
    }

    @Test
    void rejectsMalformedIdAndBodyBeforeIdentity() throws Exception {
        mvc.perform(post("/api/complexes/not-a-uuid/join-codes")
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/complexes/{complexId}/join-codes", UUID.randomUUID())
                .header("Authorization", "Bearer " + TOKEN).content("{\"userId\":\"forged\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(identity);
    }

    @Test
    void identityFailureDoesNotWrite() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        for (HttpStatus remoteStatus : List.of(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN,
                HttpStatus.BAD_GATEWAY, HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.GATEWAY_TIMEOUT)) {
            doThrow(new ApiException(remoteStatus, "Identidad no disponible"))
                    .when(identity).currentUserId(TOKEN);
            mvc.perform(post("/api/complexes/{complexId}/join-codes", complex.getId())
                    .header("Authorization", "Bearer " + TOKEN))
                    .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(remoteStatus.value()));
            assertThat(codes.count()).isZero();
        }
    }

    @Test
    void rotationRevokesPreviousIncludingExpiredActive() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        JsonNode first = generate(complex.getId());
        JoinCode old = codes.findAll().getFirst();
        jdbc.update("UPDATE join_codes SET created_at = ?, expires_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(3600)),
                java.sql.Timestamp.from(Instant.now().minusSeconds(1800)), old.getId());
        JsonNode second = generate(complex.getId());
        assertThat(second.get("code").asText()).isNotEqualTo(first.get("code").asText());
        assertThat(codes.count()).isEqualTo(2);
        JoinCode revoked = codes.findById(old.getId()).orElseThrow();
        assertThat(revoked.getStatus()).isEqualTo(JoinCodeStatus.REVOKED);
        assertThat(revoked.getRevokedAt()).isNotNull();
        assertThat(revoked.isValidAt(Instant.now())).isFalse();
        assertThat(codes.findByComplex_IdAndStatus(complex.getId(), JoinCodeStatus.ACTIVE)).isPresent();
    }

    @Test
    void historicalCollisionRegeneratesIncludingAcrossComplexes() throws Exception {
        ResidentialComplex firstComplex = complexWithRole(MembershipRole.ADMIN);
        String first = generate(firstComplex.getId()).get("code").asText();
        generate(firstComplex.getId());
        assertThat(codes.findAll().stream().filter(code -> code.getCodeHash().equals(hasher.hash(first)))
                .findFirst().orElseThrow().getStatus()).isEqualTo(JoinCodeStatus.REVOKED);
        ResidentialComplex secondComplex = complexes.save(new ResidentialComplex("Otro Conjunto", "Calle 9", "Popayán", 60));
        memberships.save(new Membership(USER, secondComplex, MembershipRole.ADMIN, null));
        doReturn(first, "K7M3PX").when(generator).generate();
        String second = generate(secondComplex.getId()).get("code").asText();
        assertThat(second).isEqualTo("K7M3PX");
        assertThat(codes.count()).isEqualTo(3);
        assertThat(codes.findAll()).extracting(JoinCode::getCodeHash).doesNotHaveDuplicates();
    }

    @Test
    void repeatedCollisionExhaustsWithoutRevokingExistingCode() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        String first = generate(complex.getId()).get("code").asText();
        doReturn(first).when(generator).generate();
        mvc.perform(post("/api/complexes/{complexId}/join-codes", complex.getId())
                .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500));
        assertThat(codes.count()).isEqualTo(1);
        assertThat(codes.findAll().getFirst().getStatus()).isEqualTo(JoinCodeStatus.ACTIVE);
    }

    @Test
    void failedInsertRollsBackRevocationOfPreviousCode() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        generate(complex.getId());
        UUID previousId = codes.findAll().getFirst().getId();
        assertThatThrownBy(() -> rotation.rotate(USER, complex.getId(), "x".repeat(65)))
                .isInstanceOf(DataIntegrityViolationException.class);
        JoinCode previous = codes.findById(previousId).orElseThrow();
        assertThat(previous.getStatus()).isEqualTo(JoinCodeStatus.ACTIVE);
        assertThat(previous.getRevokedAt()).isNull();
        assertThat(codes.count()).isEqualTo(1);
    }

    @Test
    void concurrentRotationsLeaveOnlyOneActive() throws Exception {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<String> task = () -> {
                barrier.await();
                return service.generate(complex.getId(), TOKEN).code();
            };
            var results = executor.invokeAll(List.of(task, task));
            assertThat(results.get(0).get()).isNotEqualTo(results.get(1).get());
        }
        assertThat(codes.count()).isEqualTo(2);
        assertThat(codes.findAll().stream().filter(c -> c.getStatus() == JoinCodeStatus.ACTIVE).count()).isEqualTo(1);
    }

    @Test
    void flywayConstraintsAndIndexesAreEnforcedByPostgres() {
        ResidentialComplex complex = complexWithRole(MembershipRole.ADMIN);
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        String insert = "INSERT INTO join_codes(id,complex_id,code_hash,status,created_at,expires_at,revoked_at) VALUES (?,?,?,?,?,?,?)";
        jdbc.update(insert, id, complex.getId(), "a".repeat(64), "ACTIVE", timestamp(now), timestamp(now.plusSeconds(1800)), null);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), complex.getId(), "a".repeat(64),
                "ACTIVE", timestamp(now), timestamp(now.plusSeconds(1800)), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), complex.getId(), "b".repeat(64),
                "ACTIVE", timestamp(now), timestamp(now.plusSeconds(1800)), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), UUID.randomUUID(), "c".repeat(64),
                "ACTIVE", timestamp(now), timestamp(now.plusSeconds(1800)), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), complex.getId(), "d".repeat(64),
                "INVALID", timestamp(now), timestamp(now.plusSeconds(1800)), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), complex.getId(), "e".repeat(64),
                "REVOKED", timestamp(now), timestamp(now.plusSeconds(1800)), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), complex.getId(), "f".repeat(64),
                "ACTIVE", timestamp(now), timestamp(now.minusSeconds(1)), null)).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("UPDATE join_codes SET status = 'REVOKED', revoked_at = ? WHERE id = ?", timestamp(now), id);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), complex.getId(), "a".repeat(64),
                "ACTIVE", timestamp(now), timestamp(now.plusSeconds(1800)), null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success = true", Integer.class))
                .isEqualTo(14);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE tablename='join_codes' "
                + "AND indexname='uq_join_codes_active_complex'", Integer.class)).isEqualTo(1);
    }

    private java.sql.Timestamp timestamp(Instant instant) {
        return java.sql.Timestamp.from(instant);
    }
}
