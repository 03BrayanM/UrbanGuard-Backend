package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.UpdateUnitRequest;
import co.edu.unicauca.community_service.dto.response.UpdateUnitResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("prototype")
class UnitRenamePostgresTests {
    private static final Instant NOW = Instant.parse("2026-11-06T12:00:00Z");
    private static final UUID ADMIN = UUID.fromString("84e20b30-5432-4c7d-a175-b3299b2f4450");
    private static final UUID RESIDENT = UUID.fromString("f98d7c48-67d8-4a28-b3ca-87f55c219d37");
    private static final String TOKEN = "unit-rename-jwt";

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
                .header("alg", "RS256").subject("auth0|unit-rename-admin")
                .audience(List.of("urbanguard-test"))
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN);
    }

    @Test
    void renamesAndSynchronizesCensusAndLegacyMembershipText() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Renombrado");
        Unit unit = units.save(new Unit(complex, "101"));
        Membership resident = new Membership(RESIDENT, complex, MembershipRole.RESIDENT, "101");
        resident.setUnitReference(unit);
        memberships.save(resident);
        int numberOfUnits = complexes.findById(complex.getId()).orElseThrow().getNumberOfUnits();
        when(identity.getUser(RESIDENT)).thenReturn(new IdentityClient.UserDetails(
                "auth0|resident", "resident@example.com", "Ana", "Pérez", null,
                true, NOW, NOW));

        mvc.perform(authorizedPatch(complex.getId(), unit.getId(), "{\"identifier\":\"  A-101  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(unit.getId().toString()))
                .andExpect(jsonPath("$.identifier").value("A-101"));

        Unit renamed = units.findById(unit.getId()).orElseThrow();
        assertThat(renamed.getIdentifier()).isEqualTo("A-101");
        assertThat(renamed.getNormalizedIdentifier()).isEqualTo("A-101");
        assertThat(memberships.findById(resident.getId()).orElseThrow().getUnit()).isEqualTo("A-101");
        assertThat(complexes.findById(complex.getId()).orElseThrow().getNumberOfUnits())
                .isEqualTo(numberOfUnits);

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].identifier").value("A-101"))
                .andExpect(jsonPath("$[0].residents[0].userId").value(RESIDENT.toString()));
    }

    @Test
    void acceptsTheSameIdentifierWithoutConflict() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Mismo");
        Unit unit = units.save(new Unit(complex, "A-101"));

        mvc.perform(authorizedPatch(complex.getId(), unit.getId(), "{\"identifier\":\"A-101\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.identifier").value("A-101"));

        assertThat(units.countByComplex_Id(complex.getId())).isEqualTo(1);
    }

    @Test
    void acceptsTheSameIdentifierIgnoringCaseWithoutConflict() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Mayusculas");
        Unit unit = units.save(new Unit(complex, "A-101"));

        mvc.perform(authorizedPatch(complex.getId(), unit.getId(), "{\"identifier\":\"a-101\"}"))
                .andExpect(status().isOk());

        assertThat(units.findById(unit.getId()).orElseThrow().getNormalizedIdentifier())
                .isEqualTo("A-101");
        assertThat(units.countByComplex_Id(complex.getId())).isEqualTo(1);
    }

    @Test
    void rejectsInvalidIdentifiersAndUnknownFields() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Invalidos");
        Unit unit = units.save(new Unit(complex, "101"));

        List<String> invalidBodies = List.of(
                "{\"identifier\":\"\"}",
                "{\"identifier\":null}",
                "{\"identifier\":\"   \"}",
                "{\"identifier\":\"" + "A".repeat(81) + "\"}",
                "{\"identifier\":\"A_101\"}",
                "{\"identifier\":\"A-101\",\"extra\":true}");
        for (String body : invalidBodies) {
            mvc.perform(authorizedPatch(complex.getId(), unit.getId(), body))
                    .andExpect(status().isBadRequest());
        }

        assertThat(units.findById(unit.getId()).orElseThrow().getIdentifier()).isEqualTo("101");
    }

    @Test
    void rejectsDuplicateIdentifiersIncludingDifferentCasing() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Duplicados");
        units.save(new Unit(complex, "A-101"));
        Unit target = units.save(new Unit(complex, "B-202"));

        mvc.perform(authorizedPatch(complex.getId(), target.getId(), "{\"identifier\":\"A-101\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("La unidad ya existe en este conjunto"));

        mvc.perform(authorizedPatch(complex.getId(), target.getId(), "{\"identifier\":\"a-101\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("La unidad ya existe en este conjunto"));

        assertThat(units.findById(target.getId()).orElseThrow().getIdentifier()).isEqualTo("B-202");
    }

    @Test
    void rejectsAMissingToken() throws Exception {
        ResidentialComplex complex = complexWithAdmin("SinToken");
        Unit unit = units.save(new Unit(complex, "101"));

        mvc.perform(patchUnit(complex.getId(), unit.getId(), "{\"identifier\":\"A-101\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(units.findById(unit.getId()).orElseThrow().getIdentifier()).isEqualTo("101");
    }

    @Test
    void rejectsANonAdminMember() throws Exception {
        ResidentialComplex complex = complexes.save(
                new ResidentialComplex("NoAdmin", "Calle 1", "Popayán", 1));
        memberships.save(new Membership(ADMIN, complex, MembershipRole.RESIDENT, "101"));
        Unit unit = units.save(new Unit(complex, "101"));

        mvc.perform(authorizedPatch(complex.getId(), unit.getId(), "{\"identifier\":\"A-101\"}"))
                .andExpect(status().isForbidden());

        assertThat(units.findById(unit.getId()).orElseThrow().getIdentifier()).isEqualTo("101");
    }

    @Test
    void rejectsAnAdminFromAnotherComplex() throws Exception {
        ResidentialComplex target = complexes.save(
                new ResidentialComplex("Target", "Calle 1", "Popayán", 1));
        Unit unit = units.save(new Unit(target, "101"));
        ResidentialComplex other = complexes.save(
                new ResidentialComplex("Other", "Calle 2", "Popayán", 1));
        memberships.save(new Membership(ADMIN, other, MembershipRole.ADMIN, null));

        mvc.perform(authorizedPatch(target.getId(), unit.getId(), "{\"identifier\":\"A-101\"}"))
                .andExpect(status().isForbidden());

        assertThat(units.findById(unit.getId()).orElseThrow().getIdentifier()).isEqualTo("101");
    }

    @Test
    void returnsNotFoundForAUnitFromAnotherComplex() throws Exception {
        ResidentialComplex target = complexWithAdmin("Target");
        ResidentialComplex other = complexes.save(
                new ResidentialComplex("Other", "Calle 2", "Popayán", 1));
        Unit otherUnit = units.save(new Unit(other, "101"));

        mvc.perform(authorizedPatch(target.getId(), otherUnit.getId(), "{\"identifier\":\"A-101\"}"))
                .andExpect(status().isNotFound());

        assertThat(units.findById(otherUnit.getId()).orElseThrow().getIdentifier()).isEqualTo("101");
    }

    @Test
    void returnsNotFoundForAnUnknownUnitOrComplex() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Inexistentes");
        Unit unit = units.save(new Unit(complex, "101"));

        mvc.perform(authorizedPatch(complex.getId(), UUID.randomUUID(), "{\"identifier\":\"A-101\"}"))
                .andExpect(status().isNotFound());

        mvc.perform(authorizedPatch(UUID.randomUUID(), unit.getId(), "{\"identifier\":\"A-101\"}"))
                .andExpect(status().isNotFound());

        assertThat(units.findById(unit.getId()).orElseThrow().getIdentifier()).isEqualTo("101");
    }

    @Test
    void concurrentRenamesToOneIdentifierLeaveOneWinnerAndOneConflict() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Concurrentes");
        Unit first = units.save(new Unit(complex, "101"));
        Unit second = units.save(new Unit(complex, "102"));
        CyclicBarrier barrier = new CyclicBarrier(2);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<UpdateUnitResponse> firstRename = () -> {
                barrier.await();
                return unitService.rename(complex.getId(), first.getId(),
                        new UpdateUnitRequest("C-301"));
            };
            Callable<UpdateUnitResponse> secondRename = () -> {
                barrier.await();
                return unitService.rename(complex.getId(), second.getId(),
                        new UpdateUnitRequest("C-301"));
            };
            List<Future<UpdateUnitResponse>> results =
                    executor.invokeAll(List.of(firstRename, secondRename));

            int successes = 0;
            int conflicts = 0;
            for (Future<UpdateUnitResponse> result : results) {
                try {
                    result.get();
                    successes++;
                } catch (ExecutionException ex) {
                    assertThat(ex.getCause()).isInstanceOf(ApiException.class);
                    ApiException apiException = (ApiException) ex.getCause();
                    assertThat(apiException.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(apiException.getMessage()).isEqualTo("La unidad ya existe en este conjunto");
                    conflicts++;
                }
            }
            assertThat(successes).isEqualTo(1);
            assertThat(conflicts).isEqualTo(1);
        }

        assertThat(units.findByComplex_IdAndNormalizedIdentifier(complex.getId(), "C-301")).isPresent();
        assertThat(units.countByComplex_Id(complex.getId())).isEqualTo(2);
    }

    private MockHttpServletRequestBuilder patchUnit(UUID complexId, UUID unitId, String body) {
        return patch("/api/complexes/{complexId}/units/{unitId}", complexId, unitId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private MockHttpServletRequestBuilder authorizedPatch(UUID complexId, UUID unitId, String body) {
        return patchUnit(complexId, unitId, body).header("Authorization", "Bearer " + TOKEN);
    }

    private ResidentialComplex complexWithAdmin(String name) {
        ResidentialComplex complex = complexes.save(
                new ResidentialComplex(name, "Calle 1", "Popayán", 1));
        memberships.save(new Membership(ADMIN, complex, MembershipRole.ADMIN, null));
        return complex;
    }
}
