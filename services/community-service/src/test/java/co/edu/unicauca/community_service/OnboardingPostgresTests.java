package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import jakarta.persistence.EntityManagerFactory;
import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.service.ComplexCreationTransaction;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.JoinCodeRepository;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.client.IdentityClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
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
import org.hibernate.SessionFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {
    "ACTIVATION_FIXED_CODE=0000",
    "app.security.internal-key=test-internal-key"
})
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("prototype")
class OnboardingPostgresTests {

    @Test
    void internalCheckpointAuthorizationRequiresJwtKeyAndLocalAdmin() throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex("NFC Test", "Calle NFC", "Popayán", 10));
        String path = "/internal/complexes/" + complex.getId() + "/membership-authorizations";
        String body = "{\"requiredRole\":\"ADMIN\"}";
        mvc.perform(post(path).header("X-Internal-Key", "test-internal-key")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                .header("X-Internal-Key", "wrong").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        when(identityClient.currentUserId(TOKEN)).thenReturn(USER_ID);
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                .header("X-Internal-Key", "test-internal-key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorized").value(false));
        UUID resident = UUID.randomUUID();
        memberships.saveAndFlush(new Membership(resident, complex, MembershipRole.RESIDENT, "Apto 1"));
        when(identityClient.currentUserId(TOKEN)).thenReturn(resident);
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                .header("X-Internal-Key", "test-internal-key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorized").value(false));
        UUID guard = UUID.randomUUID();
        memberships.saveAndFlush(new Membership(guard, complex, MembershipRole.GUARD, null));
        when(identityClient.currentUserId(TOKEN)).thenReturn(guard);
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                .header("X-Internal-Key", "test-internal-key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorized").value(false));
        ResidentialComplex other = complexes.save(new ResidentialComplex("Other NFC", "Calle 2", "Cali", 10));
        memberships.saveAndFlush(new Membership(USER_ID, other, MembershipRole.ADMIN, null));
        when(identityClient.currentUserId(TOKEN)).thenReturn(USER_ID);
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                .header("X-Internal-Key", "test-internal-key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorized").value(false));
        memberships.saveAndFlush(new Membership(USER_ID, complex, MembershipRole.ADMIN, null));
        mvc.perform(post(path).header("Authorization", "Bearer " + TOKEN)
                .header("X-Internal-Key", "test-internal-key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.authorized").value(true))
                .andExpect(jsonPath("$.actorUserId").value(USER_ID.toString()));
    }

    private static final UUID USER_ID = UUID.fromString("e0c12a7d-2906-4d46-9d08-380d0f18f097");
    private static final String TOKEN = "original-jwt";
    private static final String CREATE_BODY = """
            {"activationCode":"0000","name":"Conjunto Ejemplo","address":"Calle 1 # 2-3","city":"Popayán","numberOfUnits":100}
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
    @Autowired JoinRequestRepository requests;
    @Autowired UnitRepository units;
    @Autowired ComplexCreationTransaction creation;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired EntityManagerFactory entityManagerFactory;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identityClient;

    @BeforeEach
    void clean() {
        joinCodes.deleteAll();
        memberships.deleteAll();
        requests.deleteAll();
        units.deleteAll();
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
        when(identityClient.createAuth0Organization(any(UUID.class), eq("Conjunto Ejemplo"), eq(TOKEN)))
                .thenReturn("org_1");
        mvc.perform(post("/api/complexes")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.complexId").exists())
                .andExpect(jsonPath("$.membershipId").exists())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.roles").doesNotExist());
        verify(identityClient).currentUserId(TOKEN);
        verify(identityClient).createAuth0Organization(any(UUID.class), eq("Conjunto Ejemplo"), eq(TOKEN));
        assertThat(complexes.count()).isEqualTo(1);
        assertThat(memberships.count()).isEqualTo(1);
        Membership membership = memberships.findAll().getFirst();
        assertThat(membership.getUserId()).isEqualTo(USER_ID);
        assertThat(membership.getRole()).isEqualTo(MembershipRole.ADMIN);
        assertThat(membership.getUnit()).isNull();
        ResidentialComplex complex = complexes.findAll().getFirst();
        assertThat(complex.getNumberOfUnits()).isEqualTo(100);
        assertThat(complex.getAuth0OrganizationId()).isEqualTo("org_1");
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
    void unrelatedMissingRouteKeepsItsHttpStatus() throws Exception {
        mvc.perform(get("/api/missing").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());
    }

    @Test
    void hu036RequiresPositiveNumberOfUnits() throws Exception {
        for (String body : List.of(
                CREATE_BODY.replace(",\"numberOfUnits\":100", ""),
                CREATE_BODY.replace("\"numberOfUnits\":100", "\"numberOfUnits\":0"),
                CREATE_BODY.replace("\"numberOfUnits\":100", "\"numberOfUnits\":-1"))) {
            mvc.perform(post("/api/complexes")
                    .header("Authorization", "Bearer " + TOKEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(identityClient);
        assertThat(complexes.count()).isZero();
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
        CreateComplexRequest request = new CreateComplexRequest("0000", "Conjunto", "Calle 1", "Popayán", 100);
        assertThatThrownBy(() -> creation.create(null, UUID.randomUUID(), "org_x", request))
                .isInstanceOf(Exception.class);
        assertThat(complexes.count()).isZero();
        assertThat(memberships.count()).isZero();
    }

    @Test
    void membershipModelStoresExactlyOneRoleAndUnitAccordingToRole() {
        ResidentialComplex complex = complexes.save(new ResidentialComplex("Conjunto", "Calle 1", "Popayán", 100));
        assertThatThrownBy(() -> new Membership(USER_ID, complex, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Membership(USER_ID, complex, MembershipRole.RESIDENT, "   "))
                .isInstanceOf(IllegalArgumentException.class);

        Membership admin = memberships.save(new Membership(USER_ID, complex, MembershipRole.ADMIN, null));
        Membership resident = memberships.save(new Membership(UUID.randomUUID(), complex,
                MembershipRole.RESIDENT, "Apto 302"));
        Membership guard = memberships.saveAndFlush(new Membership(UUID.randomUUID(), complex,
                MembershipRole.GUARD, null));

        assertThat(memberships.findById(admin.getId()).orElseThrow().getRole()).isEqualTo(MembershipRole.ADMIN);
        assertThat(memberships.findById(resident.getId()).orElseThrow().getUnit()).isEqualTo("Apto 302");
        assertThat(memberships.findById(guard.getId()).orElseThrow().getUnit()).isNull();
    }

    @Test
    void hu036FlywayConstraintsRejectInvalidTextsRolesAndDuplicateMemberships() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO residential_complexes(id,name,address,city,number_of_units) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), "   ", "Calle 1", "Popayán", 100))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO residential_complexes(id,name,address,city,number_of_units) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), "Conjunto", "x".repeat(256), "Popayán", 100))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO residential_complexes(id,name,address,city,number_of_units) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), "Conjunto", "Calle 1", "\t", 100))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO residential_complexes(id,name,address,city,number_of_units) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), "Conjunto", "Calle 1", "Popayán", 0))
                .isInstanceOf(DataIntegrityViolationException.class);

        UUID complexId = UUID.randomUUID();
        UUID membershipId = UUID.randomUUID();
        jdbc.update("INSERT INTO residential_complexes(id,name,address,city,number_of_units) VALUES (?,?,?,?,?)",
                complexId, "Conjunto", "Calle 1", "Popayán", 100);
        jdbc.update("INSERT INTO memberships(id,user_id,complex_id,role,unit) VALUES (?,?,?,?,?)",
                membershipId, USER_ID, complexId, "ADMIN", null);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO memberships(id,user_id,complex_id,role,unit) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), USER_ID, complexId, "GUARD", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO memberships(id,user_id,complex_id,role,unit) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), UUID.randomUUID(), complexId, "OWNER", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO memberships(id,user_id,complex_id,role,unit) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), UUID.randomUUID(), complexId, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO memberships(id,user_id,complex_id,role,unit) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "ADMIN", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT to_regclass('membership_roles') IS NULL", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success = true", Integer.class)).isEqualTo(11);
    }

    @Test
    void vl4AddsAuth0OrganizationIdAndNaturalKeyUniqueness() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO residential_complexes(id,name,address,city,number_of_units,auth0_organization_id) "
                        + "VALUES (?,?,?,?,?,?)",
                id, "Conjunto", "Calle 1", "Popayán", 100, "org_1");
        assertThat(jdbc.queryForObject(
                "SELECT auth0_organization_id FROM residential_complexes WHERE id = ?", String.class, id))
                .isEqualTo("org_1");
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO residential_complexes(id,name,address,city,number_of_units) VALUES (?,?,?,?,?)",
                UUID.randomUUID(), "Conjunto", "Calle 1", "Popayán", 50))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void hu036RetryIsIdempotentAndDoesNotCreateSecondOrganization() throws Exception {
        when(identityClient.currentUserId(TOKEN)).thenReturn(USER_ID);
        when(identityClient.createAuth0Organization(any(UUID.class), eq("Conjunto Ejemplo"), eq(TOKEN)))
                .thenReturn("org_1");

        String firstBody = mvc.perform(post("/api/complexes")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String retryBody = mvc.perform(post("/api/complexes")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(retryBody).isEqualTo(firstBody);
        assertThat(complexes.count()).isEqualTo(1);
        assertThat(memberships.count()).isEqualTo(1);
        verify(identityClient, times(1)).createAuth0Organization(any(UUID.class), eq("Conjunto Ejemplo"),
                eq(TOKEN));
    }

    @Test
    void hu036DuplicateOwnedByAnotherUserIsConflict() throws Exception {
        UUID otherUser = UUID.randomUUID();
        ResidentialComplex existing = complexes.save(
                new ResidentialComplex("Conjunto Ejemplo", "Calle 1 # 2-3", "Popayán", 100));
        memberships.save(new Membership(otherUser, existing, MembershipRole.ADMIN, null));
        when(identityClient.currentUserId(TOKEN)).thenReturn(USER_ID);

        mvc.perform(post("/api/complexes")
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY))
                .andExpect(status().isConflict());

        verify(identityClient, org.mockito.Mockito.never())
                .createAuth0Organization(any(UUID.class), any(String.class), any(String.class));
        assertThat(complexes.count()).isEqualTo(1);
        assertThat(memberships.count()).isEqualTo(1);
    }

    @Test
    void listingReturnsEmptyForUserWithoutMembershipsAndRequiresJwt() throws Exception {
        when(identityClient.currentUserId(TOKEN)).thenReturn(USER_ID);
        mvc.perform(get("/api/complexes").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo("[]"));
        verify(identityClient).currentUserId(TOKEN);
        mvc.perform(get("/api/complexes")).andExpect(status().isUnauthorized());
    }

    @Test
    void listingReturnsOnlyCurrentUsersComplexesWithMembershipRoleAndUnit() throws Exception {
        UUID otherUser = UUID.randomUUID();
        ResidentialComplex shared = complexes.save(new ResidentialComplex(
                "Compartido", "Calle 1", "Popayán", 80));
        ResidentialComplex administered = complexes.save(new ResidentialComplex(
                "Administrado", "Calle 2", "Cali", 120));
        ResidentialComplex guarded = complexes.save(new ResidentialComplex(
                "Custodiado", "Calle 3", "Pasto", 45));
        ResidentialComplex foreign = complexes.save(new ResidentialComplex(
                "Ajeno", "Calle 4", "Bogotá", 60));

        memberships.save(new Membership(USER_ID, shared, MembershipRole.RESIDENT, "Apto 302"));
        memberships.save(new Membership(otherUser, shared, MembershipRole.RESIDENT, "Apto 901"));
        memberships.save(new Membership(USER_ID, administered, MembershipRole.ADMIN, null));
        memberships.save(new Membership(USER_ID, guarded, MembershipRole.GUARD, null));
        memberships.saveAndFlush(new Membership(otherUser, foreign, MembershipRole.ADMIN, null));
        when(identityClient.currentUserId(TOKEN)).thenReturn(USER_ID);

        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();

        String body = mvc.perform(get("/api/complexes").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode response = mapper.readTree(body);
        assertThat(response).hasSize(3);
        JsonNode resident = findById(response, shared.getId());
        assertThat(resident.get("numberOfUnits").asInt()).isEqualTo(80);
        assertThat(resident.get("role").asText()).isEqualTo("RESIDENT");
        assertThat(resident.get("unit").asText()).isEqualTo("Apto 302");
        assertThat(findById(response, administered.getId()).get("role").asText()).isEqualTo("ADMIN");
        assertThat(findById(response, guarded.getId()).get("role").asText()).isEqualTo("GUARD");
        assertThat(response.toString()).doesNotContain("Apto 901", foreign.getId().toString());
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
        verify(identityClient).currentUserId(TOKEN);
    }

    @Test
    void listingPropagatesIdentityErrorsWithoutReturningData() throws Exception {
        for (HttpStatus status : List.of(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN,
                HttpStatus.BAD_GATEWAY, HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.GATEWAY_TIMEOUT)) {
            org.mockito.Mockito.reset(identityClient);
            doThrow(new ApiException(status, "Identidad no disponible"))
                    .when(identityClient).currentUserId(TOKEN);
            mvc.perform(get("/api/complexes").header("Authorization", "Bearer " + TOKEN))
                    .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(status.value()));
        }
    }

    @Test
    void hu036DistinctConcurrentRequestsMayCreateTwoComplexes() throws Exception {
        CreateComplexRequest first = new CreateComplexRequest("0000", "Conjunto", "Calle 1", "Popayán", 100);
        CreateComplexRequest second = new CreateComplexRequest("0000", "Otro Conjunto", "Calle 9", "Popayán", 60);
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<UUID> callA = () -> {
                barrier.await();
                return creation.create(USER_ID, UUID.randomUUID(), "org_a", first).complexId();
            };
            Callable<UUID> callB = () -> {
                barrier.await();
                return creation.create(USER_ID, UUID.randomUUID(), "org_b", second).complexId();
            };
            List<Future<UUID>> results = executor.invokeAll(List.of(callA, callB));
            assertThat(results.get(0).get()).isNotEqualTo(results.get(1).get());
        }
        assertThat(complexes.count()).isEqualTo(2);
        assertThat(memberships.count()).isEqualTo(2);
    }

    private JsonNode findById(JsonNode response, UUID id) {
        for (JsonNode item : response) {
            if (id.toString().equals(item.get("id").asText())) {
                return item;
            }
        }
        throw new AssertionError("No se encontró el conjunto " + id);
    }
}
