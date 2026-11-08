package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.CreateUnitResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import co.edu.unicauca.community_service.service.UnitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
class UnitRegistrationPostgresTests {
    private static final Instant NOW = Instant.parse("2026-11-06T12:00:00Z");
    private static final UUID ADMIN = UUID.fromString("c4b3f4cc-0ea7-44b0-9e37-f3724dd4e0f1");
    private static final String TOKEN = "unit-registration-jwt";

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
        registry.add("VISITOR_TOKEN_ENCRYPTION_KEY", () -> "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
    }

    @Autowired MockMvc mvc;
    @Autowired ResidentialComplexRepository complexes;
    @Autowired MembershipRepository memberships;
    @Autowired UnitRepository units;
    @Autowired JoinRequestRepository joinRequests;
    @Autowired UnitService unitService;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identity;

    @BeforeEach
    void setUp() {
        joinRequests.deleteAll();
        memberships.deleteAll();
        units.deleteAll();
        complexes.deleteAll();
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256").subject("auth0|unit-admin")
                .audience(List.of("urbanguard-test"))
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN);
    }

    @Test
    void createsTheNextNumericUnitAndUpdatesTheRealCount() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Siguiente");
        units.save(new Unit(complex, "1"));
        units.save(new Unit(complex, "2"));

        mvc.perform(post("/api/complexes/{complexId}/units", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.identifier").value("3"))
                .andExpect(jsonPath("$.numberOfUnits").value(3));

        assertThat(units.countByComplex_Id(complex.getId())).isEqualTo(3);
        assertThat(complexes.findById(complex.getId()).orElseThrow().getNumberOfUnits()).isEqualTo(3);
        assertThat(units.findByComplex_IdAndNormalizedIdentifier(complex.getId(), "3")).isPresent();
    }

    @Test
    void usesTheHighestNumericIdentifierAndIgnoresNonNumericOnes() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Huecos");
        units.save(new Unit(complex, "1"));
        units.save(new Unit(complex, "2"));
        units.save(new Unit(complex, "4"));
        units.save(new Unit(complex, "A-101"));
        units.save(new Unit(complex, "B-202"));

        mvc.perform(post("/api/complexes/{complexId}/units", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.identifier").value("5"))
                .andExpect(jsonPath("$.numberOfUnits").value(6));

        assertThat(units.findByComplex_IdAndNormalizedIdentifier(complex.getId(), "5")).isPresent();
    }

    @Test
    void startsAtOneWhenThereAreNoNumericIdentifiers() throws Exception {
        ResidentialComplex complex = complexWithAdmin("SinNumericos");
        units.save(new Unit(complex, "A-101"));

        mvc.perform(post("/api/complexes/{complexId}/units", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.identifier").value("1"))
                .andExpect(jsonPath("$.numberOfUnits").value(2));
    }

    @Test
    void consecutiveCallsCreateDifferentUnits() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Consecutivas");

        mvc.perform(post("/api/complexes/{complexId}/units", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.identifier").value("1"))
                .andExpect(jsonPath("$.numberOfUnits").value(1));

        mvc.perform(post("/api/complexes/{complexId}/units", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.identifier").value("2"))
                .andExpect(jsonPath("$.numberOfUnits").value(2));

        assertThat(units.countByComplex_Id(complex.getId())).isEqualTo(2);
    }

    @Test
    void concurrentCallsCreateDifferentUnitsWithoutCollisions() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Concurrentes");
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<CreateUnitResponse> first = () -> {
                barrier.await();
                return unitService.create(complex.getId());
            };
            Callable<CreateUnitResponse> second = () -> {
                barrier.await();
                return unitService.create(complex.getId());
            };
            List<Future<CreateUnitResponse>> results = executor.invokeAll(List.of(first, second));
            CreateUnitResponse firstResult = results.get(0).get();
            CreateUnitResponse secondResult = results.get(1).get();
            assertThat(firstResult.identifier()).isNotEqualTo(secondResult.identifier());
            assertThat(List.of(firstResult.identifier(), secondResult.identifier()))
                    .containsExactlyInAnyOrder("1", "2");
        }

        assertThat(units.countByComplex_Id(complex.getId())).isEqualTo(2);
        assertThat(complexes.findById(complex.getId()).orElseThrow().getNumberOfUnits()).isEqualTo(2);
    }

    @Test
    void rejectsANonAdminAndAnUnknownComplex() throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                "Restringido", "Calle 1", "Popayán", 1));
        memberships.save(new Membership(ADMIN, complex, MembershipRole.RESIDENT, "1"));

        mvc.perform(post("/api/complexes/{complexId}/units", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/complexes/{complexId}/units", UUID.randomUUID())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());

        assertThat(units.countByComplex_Id(complex.getId())).isZero();
    }

    private ResidentialComplex complexWithAdmin(String name) {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(name, "Calle 1", "Popayán", 1));
        memberships.save(new Membership(ADMIN, complex, MembershipRole.ADMIN, null));
        return complex;
    }
}
