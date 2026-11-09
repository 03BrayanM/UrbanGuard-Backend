package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.OwnerTenant;
import co.edu.unicauca.community_service.entity.ResidentType;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.OwnerTenantRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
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
class ApartmentCensusPostgresTests {
    private static final Instant NOW = Instant.parse("2026-10-31T12:00:00Z");
    private static final UUID ADMIN = UUID.fromString("6c0f1cc8-7262-4c61-8cf4-cf5a68fc4c1e");
    private static final UUID RESIDENT = UUID.fromString("65aa33ae-d48d-41d7-ae90-288cba2e6492");
    private static final UUID LEGACY_RESIDENT = UUID.fromString("909a0d4c-9a7f-4f34-9a7f-c50b52a7fb93");
    private static final UUID OTHER_COMPLEX_RESIDENT =
            UUID.fromString("497a6047-00ad-4802-87c0-d9849e3b3620");
    private static final String TOKEN = "apartment-census-jwt";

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
    @Autowired UnitRepository units;
    @Autowired MembershipRepository memberships;
    @Autowired OwnerTenantRepository ownerTenants;
    @Autowired JoinRequestRepository joinRequests;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identity;

    @BeforeEach
    void setUp() {
        joinRequests.deleteAll();
        memberships.deleteAll();
        units.deleteAll();
        complexes.deleteAll();
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256").subject("auth0|census-admin")
                .audience(List.of("urbanguard-test"))
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN);
    }

    @Test
    void listsAllUnitsAndOnlyExplicitlyLinkedResidentsFromRequestedComplex() throws Exception {
        ResidentialComplex complex = complex("Census");
        Unit first = units.save(new Unit(complex, "101"));
        units.save(new Unit(complex, "102"));
        ResidentialComplex otherComplex = complex("Other");
        Unit otherUnit = units.save(new Unit(otherComplex, "101"));

        memberships.save(new Membership(ADMIN, complex, MembershipRole.ADMIN, null));
        Membership linkedResident = new Membership(RESIDENT, complex, MembershipRole.RESIDENT, "101");
        linkedResident.setUnitReference(first);
        memberships.save(linkedResident);
        memberships.save(new Membership(LEGACY_RESIDENT, complex, MembershipRole.RESIDENT, "102"));
        Membership otherResident = new Membership(
                OTHER_COMPLEX_RESIDENT, otherComplex, MembershipRole.RESIDENT, "101");
        otherResident.setUnitReference(otherUnit);
        memberships.save(otherResident);

        when(identity.getUser(RESIDENT)).thenReturn(new IdentityClient.UserDetails(
                "auth0|resident", "resident@example.com", "Ana", "Pérez", null,
                true, NOW, NOW));

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId()).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].identifier").value("101"))
                .andExpect(jsonPath("$[0].residents.length()").value(1))
                .andExpect(jsonPath("$[0].residents[0].userId").value(RESIDENT.toString()))
                .andExpect(jsonPath("$[0].residents[0].fullName").value("Ana Pérez"))
                .andExpect(jsonPath("$[1].identifier").value("102"))
                .andExpect(jsonPath("$[1].residents.length()").value(0));

        verify(identity).getUser(RESIDENT);
    }

    @Test
    void requiresAnAdminMembershipAndReturnsNotFoundForUnknownComplex() throws Exception {
        ResidentialComplex complex = complex("Restricted");
        memberships.save(new Membership(ADMIN, complex, MembershipRole.RESIDENT, "101"));

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/complexes/{complexId}/census", UUID.randomUUID())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());

        verify(identity, times(2)).currentUserId(TOKEN);
        verifyNoMoreInteractions(identity);
    }

    @Test
    void filtersOwnerTenantRecordsByActiveStateWithoutDeletingHistory() throws Exception {
        ResidentialComplex complex = complex("Lifecycle census");
        Unit unit = units.save(new Unit(complex, "201"));
        memberships.save(new Membership(ADMIN, complex, MembershipRole.ADMIN, null));
        OwnerTenant activeResident = new OwnerTenant(
                complex, unit, ResidentType.OWNER, "Ana", "Activa", "1001",
                "ana@example.com", "3000000001");
        OwnerTenant inactiveResident = new OwnerTenant(
                complex, unit, ResidentType.TENANT, "Luis", "Inactivo", "1002",
                "luis@example.com", "3000000002");
        inactiveResident.deactivate();
        ownerTenants.saveAll(List.of(activeResident, inactiveResident));

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .queryParam("estado", "activos")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].residents.length()").value(1))
                .andExpect(jsonPath("$[0].residents[0].fullName").value("Ana Activa"))
                .andExpect(jsonPath("$[0].residents[0].active").value(true));

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .queryParam("estado", "inactivos")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].residents.length()").value(1))
                .andExpect(jsonPath("$[0].residents[0].fullName").value("Luis Inactivo"))
                .andExpect(jsonPath("$[0].residents[0].active").value(false));

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .queryParam("estado", "todos")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].residents.length()").value(2));
    }

    @Test
    void censusIncludesInactiveResidentMembershipsAndAllowsReactivation() throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                UUID.randomUUID(), "Membership census", "Street", "Popayán", 2, "org_census"));
        Unit unit = units.save(new Unit(complex, "301"));
        memberships.save(new Membership(ADMIN, complex, MembershipRole.ADMIN, null));
        Membership activeResident = new Membership(RESIDENT, complex, MembershipRole.RESIDENT, "301");
        activeResident.setUnitReference(unit);
        memberships.save(activeResident);
        Membership inactiveResident = new Membership(LEGACY_RESIDENT, complex, MembershipRole.RESIDENT, "301");
        inactiveResident.setUnitReference(unit);
        inactiveResident.deactivate();
        memberships.save(inactiveResident);
        when(identity.getUser(RESIDENT)).thenReturn(userDetails("auth0|resident", "Ana", "Activa"));
        when(identity.getUser(LEGACY_RESIDENT)).thenReturn(userDetails("auth0|legacy", "Luis", "Inactivo"));

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .queryParam("estado", "activos")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].residents.length()").value(1))
                .andExpect(jsonPath("$[0].residents[0].membershipId").value(activeResident.getId().toString()))
                .andExpect(jsonPath("$[0].residents[0].active").value(true));

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .queryParam("estado", "inactivos")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].residents.length()").value(1))
                .andExpect(jsonPath("$[0].residents[0].membershipId").value(inactiveResident.getId().toString()))
                .andExpect(jsonPath("$[0].residents[0].active").value(false));

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .queryParam("estado", "todos")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].residents.length()").value(2));

        mvc.perform(delete("/api/complexes/{complexId}/units/{unitId}/residents/{residentId}",
                        complex.getId(), unit.getId(), activeResident.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNoContent());
        assertThat(memberships.findById(activeResident.getId()).orElseThrow().isActive()).isFalse();
        verify(identity).removeOrganizationMember("org_census", "auth0|resident");

        mvc.perform(post("/api/complexes/{complexId}/units/{unitId}/residents/{residentId}/reactivate",
                        complex.getId(), unit.getId(), activeResident.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNoContent());
        assertThat(memberships.findById(activeResident.getId()).orElseThrow().isActive()).isTrue();
        verify(identity).addOrganizationMember("org_census", "auth0|resident", "RESIDENT", true);
    }

    private static IdentityClient.UserDetails userDetails(String subject, String nombres, String apellidos) {
        return new IdentityClient.UserDetails(
                subject, subject + "@example.com", nombres, apellidos, null, true, NOW, NOW);
    }

    private ResidentialComplex complex(String name) {
        return complexes.save(new ResidentialComplex(name, "Street", "Popayán", 2));
    }
}
