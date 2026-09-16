package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.service.ComplexCreationTransaction;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.client.IdentityClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("prototype")
class OnboardingPostgresTests {

    private static final UUID USER_ID = UUID.fromString("e0c12a7d-2906-4d46-9d08-380d0f18f097");
    private static final String TOKEN = "original-jwt";
    private static final String CREATE_BODY = """
            {"activationCode":"0000","name":"Conjunto Ejemplo","address":"Calle 1 # 2-3","city":"Popayán"}
            """;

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
    }

    @Autowired MockMvc mvc;
    @Autowired ResidentialComplexRepository complexes;
    @Autowired MembershipRepository memberships;
    @Autowired co.edu.unicauca.community_service.repository.JoinCodeRepository joinCodes;
    @Autowired ComplexCreationTransaction creation;
    @Autowired JdbcTemplate jdbc;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identityClient;

    @BeforeEach
    void clean() {
        joinCodes.deleteAll();
        memberships.deleteAll();
        complexes.deleteAll();
        org.mockito.Mockito.reset(jwtDecoder, identityClient);
        Instant now = Instant.now();
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256")
                .subject("auth0|creator")
                .audience(List.of("urbanguard-test"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .build());
    }

    @Test
    void hu035RequestAcceptsAuthenticatedUserWithoutLeakingCodeOrWriting() throws Exception {
        mvc.perform(post("/api/activations/verification-requests").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isAccepted())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
        assertThat(complexes.count()).isZero();
        assertThat(memberships.count()).isZero();
        verifyNoInteractions(identityClient);
    }

    @Test
    void hu035RequestAndVerificationRequireJwt() throws Exception {
        mvc.perform(post("/api/activations/verification-requests"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mvc.perform(post("/api/activations/verifications")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"0000\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void hu035RequestRejectsAnyBody() throws Exception {
        mvc.perform(post("/api/activations/verification-requests")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.TEXT_PLAIN)
                .content("   "))
                .andExpect(status().isBadRequest());
    }

    @Test
    void hu035VerificationAcceptsValidCodeWithoutCallingIdentityOrWriting() throws Exception {
        mvc.perform(post("/api/activations/verifications")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"0000\"}"))
                .andExpect(status().isNoContent())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
        assertThat(complexes.count()).isZero();
        assertThat(memberships.count()).isZero();
        verifyNoInteractions(identityClient);
    }

    @Test
    void hu035VerificationRejectsWrongCodeAndUnknownFields() throws Exception {
        mvc.perform(post("/api/activations/verifications")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"wrong\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422));
        mvc.perform(post("/api/activations/verifications")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"0000\",\"userId\":\"forged\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/activations/verifications")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"0000\"}{\"role\":\"ADMIN\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(identityClient);
    }

    @Test
    void hu036CreatesComplexMembershipAndAdminForReturnedUserUuid() throws Exception {
        when(identityClient.currentUserId(TOKEN)).thenReturn(USER_ID);
        mvc.perform(post("/api/complexes")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.complexId").exists())
                .andExpect(jsonPath("$.membershipId").exists())
                .andExpect(jsonPath("$.roles[0]").value("ADMIN"));
        verify(identityClient).currentUserId(TOKEN);
        assertThat(complexes.count()).isEqualTo(1);
        assertThat(memberships.count()).isEqualTo(1);
        Membership membership = memberships.findAll().getFirst();
        assertThat(membership.getUserId()).isEqualTo(USER_ID);
        assertThat(membership.getRoles()).containsExactly(MembershipRole.ADMIN);
    }

    @Test
    void hu036RejectsWrongCodeAndInvalidOrAuthoritativeFieldsBeforeIdentity() throws Exception {
        mvc.perform(post("/api/complexes")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY.replace("0000", "wrong")))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/complexes")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY.replace("Conjunto Ejemplo", "   ")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/complexes")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY.replace("}", ",\"userId\":\"forged\"}")))
                .andExpect(status().isBadRequest());
        assertThat(complexes.count()).isZero();
        verifyNoInteractions(identityClient);
    }

    @Test
    void hu036RequiresJwt() throws Exception {
        mvc.perform(post("/api/complexes").contentType(MediaType.APPLICATION_JSON).content(CREATE_BODY))
                .andExpect(status().isUnauthorized());
        assertThat(complexes.count()).isZero();
    }

    @Test
    void unrelatedMissingRouteAndWrongMethodKeepTheirHttpStatus() throws Exception {
        mvc.perform(get("/api/complexes").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/api/missing").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());
    }

    @Test
    void hu036RemoteFailuresNeverCreateAnything() throws Exception {
        for (HttpStatus status : List.of(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN,
                HttpStatus.BAD_GATEWAY, HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.GATEWAY_TIMEOUT)) {
            doThrow(new ApiException(status, "Identidad no disponible"))
                    .when(identityClient).currentUserId(TOKEN);
            mvc.perform(post("/api/complexes")
                    .header("Authorization", "Bearer " + TOKEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(CREATE_BODY))
                    .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(status.value()));
            assertThat(complexes.count()).isZero();
            assertThat(memberships.count()).isZero();
        }
    }

    @Test
    void hu036RollsBackComplexWhenMembershipCannotBePersisted() {
        CreateComplexRequest request = new CreateComplexRequest("0000", "Conjunto", "Calle 1", "Popayán");
        assertThatThrownBy(() -> creation.create(null, request)).isInstanceOf(Exception.class);
        assertThat(complexes.count()).isZero();
        assertThat(memberships.count()).isZero();
    }

    @Test
    void hu036MembershipModelStoresMultipleRoles() {
        ResidentialComplex complex = complexes.save(new ResidentialComplex("Conjunto", "Calle 1", "Popayán"));
        assertThatThrownBy(() -> new Membership(USER_ID, complex, Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        Membership membership = memberships.saveAndFlush(new Membership(USER_ID, complex,
                Set.of(MembershipRole.ADMIN, MembershipRole.GUARD)));
        assertThat(memberships.findById(membership.getId()).orElseThrow().getRoles())
                .containsExactlyInAnyOrder(MembershipRole.ADMIN, MembershipRole.GUARD);
    }

    @Test
    void hu036FlywayConstraintsRejectInvalidTextsRolesAndDuplicateMemberships() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO residential_complexes(id,name,address,city) VALUES (?,?,?,?)",
                UUID.randomUUID(), "   ", "Calle 1", "Popayán"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO residential_complexes(id,name,address,city) VALUES (?,?,?,?)",
                UUID.randomUUID(), "Conjunto", "x".repeat(256), "Popayán"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO residential_complexes(id,name,address,city) VALUES (?,?,?,?)",
                UUID.randomUUID(), "Conjunto", "Calle 1", "\t"))
                .isInstanceOf(DataIntegrityViolationException.class);

        UUID complexId = UUID.randomUUID();
        UUID membershipId = UUID.randomUUID();
        jdbc.update("INSERT INTO residential_complexes(id,name,address,city) VALUES (?,?,?,?)",
                complexId, "Conjunto", "Calle 1", "Popayán");
        jdbc.update("INSERT INTO memberships(id,user_id,complex_id) VALUES (?,?,?)",
                membershipId, USER_ID, complexId);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO memberships(id,user_id,complex_id) VALUES (?,?,?)",
                UUID.randomUUID(), USER_ID, complexId))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO membership_roles(membership_id,role) VALUES (?,?)", membershipId, "OWNER"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO membership_roles(membership_id,role) VALUES (?,?)", UUID.randomUUID(), "ADMIN"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO memberships(id,user_id,complex_id) VALUES (?,?,?)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void hu036DistinctConcurrentRequestsMayCreateTwoComplexes() throws Exception {
        CreateComplexRequest request = new CreateComplexRequest("0000", "Conjunto", "Calle 1", "Popayán");
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<UUID> call = () -> {
                barrier.await();
                return creation.create(USER_ID, request).complexId();
            };
            List<Future<UUID>> results = executor.invokeAll(List.of(call, call));
            assertThat(results.get(0).get()).isNotEqualTo(results.get(1).get());
        }
        assertThat(complexes.count()).isEqualTo(2);
        assertThat(memberships.count()).isEqualTo(2);
    }
}
