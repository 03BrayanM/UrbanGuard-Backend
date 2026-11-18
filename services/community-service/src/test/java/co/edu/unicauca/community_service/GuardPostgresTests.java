package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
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

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("prototype")
class GuardPostgresTests {

    private static final UUID ADMIN_ID = UUID.fromString("b33b87c1-12cd-4795-8e67-4fb712c7a409");
    private static final UUID GUARD_PUBLIC_ID = UUID.fromString("c44c87c1-12cd-4795-8e67-4fb712c7a410");
    private static final String TOKEN = "guard-admin-jwt";
    private static final String AUTH0_SUB = "auth0|guard-new";
    private static final String ORG_ID = "org_test_guard";
    private static final String TEST_SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    private static final String BODY = """
            {"email":"guard@example.com","nombres":"Carlos","apellidos":"Pérez","telefono":"3001234567"}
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
        registry.add("JOIN_CODE_HMAC_SECRET", () -> TEST_SECRET);
    }

    @Autowired MockMvc mvc;
    @Autowired ResidentialComplexRepository complexes;
    @Autowired MembershipRepository memberships;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identity;

    @BeforeEach
    void clean() {
        memberships.deleteAll();
        complexes.deleteAll();
        org.mockito.Mockito.reset(jwtDecoder, identity);
        Instant now = Instant.now();
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256").subject("auth0|admin")
                .audience(List.of("urbanguard-test"))
                .issuedAt(now).expiresAt(now.plusSeconds(300)).build());
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN_ID);
    }

    private ResidentialComplex complexAsAdmin() {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Guard", "Calle 10", "Popayán", 20, ORG_ID));
        memberships.save(new Membership(ADMIN_ID, complex, MembershipRole.ADMIN, null));
        return complex;
    }

    private void stubStaffCreated(boolean created) {
        when(identity.createStaffUser("guard@example.com", "Carlos", "Pérez", "3001234567"))
                .thenReturn(new IdentityClient.StaffUser(
                        GUARD_PUBLIC_ID, AUTH0_SUB, "guard@example.com", "Carlos", "Pérez",
                        "3001234567", true, created));
    }

    @Test
    void adminCreaVigilanteConExito() throws Exception {
        ResidentialComplex complex = complexAsAdmin();
        stubStaffCreated(true);

        mvc.perform(post("/api/complexes/{complexId}/guards", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.membershipId").exists())
                .andExpect(jsonPath("$.userId").value(GUARD_PUBLIC_ID.toString()))
                .andExpect(jsonPath("$.email").value("guard@example.com"))
                .andExpect(jsonPath("$.nombres").value("Carlos"))
                .andExpect(jsonPath("$.role").value("GUARD"));

        verify(identity, never()).promoteRole(any(), any());
        verify(identity).addOrganizationMember(ORG_ID, AUTH0_SUB, "GUARD", true);
        assertThat(memberships.findByUserIdAndComplex_Id(GUARD_PUBLIC_ID, complex.getId()))
                .isPresent()
                .get()
                .extracting(Membership::getRole)
                .isEqualTo(MembershipRole.GUARD);
    }

    @Test
    void listaYcambiaEstadoDeMembershipSinBloquearLaCuentaGlobal() throws Exception {
        ResidentialComplex complex = complexAsAdmin();
        Membership guard = new Membership(GUARD_PUBLIC_ID, complex, MembershipRole.GUARD, null);
        guard.deactivate();
        memberships.save(guard);
        when(identity.getUser(GUARD_PUBLIC_ID)).thenReturn(new IdentityClient.UserDetails(
                AUTH0_SUB, "guard@example.com", "Carlos", "Pérez", "3001234567",
                true, Instant.now(), Instant.now()));

        mvc.perform(get("/api/complexes/{complexId}/guards", complex.getId())
                        .param("estado", "inactivos")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].membershipId").value(guard.getId().toString()))
                .andExpect(jsonPath("$[0].active").value(false))
                .andExpect(jsonPath("$[0].nombres").value("Carlos"));

        mvc.perform(delete("/api/complexes/{complexId}/guards/{membershipId}",
                        complex.getId(), guard.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNoContent());

        assertThat(memberships.findById(guard.getId())).get().extracting(Membership::isActive).isEqualTo(false);
        verify(identity).removeOrganizationMember(ORG_ID, AUTH0_SUB);
        verify(identity, never()).deactivateUser(GUARD_PUBLIC_ID);

        mvc.perform(post("/api/complexes/{complexId}/guards/{membershipId}/reactivate",
                        complex.getId(), guard.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNoContent());

        assertThat(memberships.findById(guard.getId())).get().extracting(Membership::isActive).isEqualTo(true);
        verify(identity).addOrganizationMember(ORG_ID, AUTH0_SUB, "GUARD", true);
    }

    @Test
    void duplicadoEnMismoConjuntoEs409() throws Exception {
        ResidentialComplex complex = complexAsAdmin();
        memberships.save(new Membership(GUARD_PUBLIC_ID, complex, MembershipRole.GUARD, null));
        stubStaffCreated(false);

        mvc.perform(post("/api/complexes/{complexId}/guards", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("El vigilante ya es personal de este conjunto"));

        verify(identity, never()).deactivateUser(any());
    }

    @Test
    void emailPreexistenteDeOtroConjuntoPuedeAgregarseAqui() throws Exception {
        ResidentialComplex other = complexes.save(new ResidentialComplex(
                UUID.randomUUID(), "Otro", "Calle 2", "Popayán", 10, "org_other"));
        memberships.save(new Membership(GUARD_PUBLIC_ID, other, MembershipRole.GUARD, null));

        ResidentialComplex complex = complexAsAdmin();
        stubStaffCreated(false);

        mvc.perform(post("/api/complexes/{complexId}/guards", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("GUARD"));

        assertThat(memberships.findByUserIdAndComplex_Id(GUARD_PUBLIC_ID, complex.getId())).isPresent();
        assertThat(memberships.findByUserIdAndComplex_Id(GUARD_PUBLIC_ID, other.getId())).isPresent();
        verify(identity, never()).deactivateUser(any());
    }

    @Test
    void validacionPorCampoEnMensaje() throws Exception {
        ResidentialComplex complex = complexAsAdmin();

        mvc.perform(post("/api/complexes/{complexId}/guards", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\",\"nombres\":\"Carlos\",\"apellidos\":\"Pérez\",\"telefono\":\"300\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("email")));

        verify(identity, never()).createStaffUser(any(), any(), any(), any());
    }

    @Test
    void carreraConcurrenteSoloUnaMembresia() throws Exception {
        ResidentialComplex complex = complexAsAdmin();
        AtomicInteger staffCalls = new AtomicInteger();
        when(identity.createStaffUser(any(), any(), any(), any())).thenAnswer(inv -> {
            staffCalls.incrementAndGet();
            return new IdentityClient.StaffUser(
                    GUARD_PUBLIC_ID, AUTH0_SUB, "guard@example.com", "Carlos", "Pérez",
                    "3001234567", true, staffCalls.get() == 1);
        });

        CyclicBarrier barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> call = () -> {
                barrier.await();
                return mvc.perform(post("/api/complexes/{complexId}/guards", complex.getId())
                                .header("Authorization", "Bearer " + TOKEN)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(BODY))
                        .andReturn().getResponse().getStatus();
            };
            List<Future<Integer>> results = executor.invokeAll(List.of(call, call));
            List<Integer> statuses = List.of(results.get(0).get(), results.get(1).get());
            assertThat(statuses).contains(201);
            assertThat(statuses.stream().filter(s -> s == 201 || s == 409).count()).isEqualTo(2);
        }

        assertThat(memberships.findByUserIdAndComplex_Id(GUARD_PUBLIC_ID, complex.getId())).isPresent();
        long guardCount = memberships.findAll().stream()
                .filter(m -> m.getUserId().equals(GUARD_PUBLIC_ID) && m.getComplex().getId().equals(complex.getId()))
                .count();
        assertThat(guardCount).isEqualTo(1);
    }

    @Test
    void adminAjenoRecibe403() throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                UUID.randomUUID(), "Ajeno", "Calle 3", "Popayán", 5, ORG_ID));

        mvc.perform(post("/api/complexes/{complexId}/guards", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden());

        verify(identity, never()).createStaffUser(any(), any(), any(), any());
    }
}
