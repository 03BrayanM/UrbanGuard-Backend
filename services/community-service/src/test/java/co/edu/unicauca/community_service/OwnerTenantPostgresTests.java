package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.OwnerTenant;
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
class OwnerTenantPostgresTests {

    private static final Instant NOW = Instant.parse("2026-11-08T12:00:00Z");
    private static final UUID ADMIN = UUID.fromString("1a0e58d2-4db3-4c04-b73a-3bcb1de4ef01");
    private static final UUID OTHER_ADMIN = UUID.fromString("1a0e58d2-4db3-4c04-b73a-3bcb1de4ef02");
    private static final String TOKEN = "owner-tenant-jwt";
    private static final String OWNER_BODY = """
            {"type":"OWNER","nombres":"Ana","apellidos":"Pérez","documento":"123456789",
             "email":"ana@example.com","telefono":"3001234567"}
            """;
    private static final String TENANT_BODY = """
            {"type":"TENANT","nombres":"Carlos","apellidos":"Ruiz","documento":"987654321",
             "email":"carlos@example.com","telefono":"3007654321"}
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
    @Autowired UnitRepository units;
    @Autowired OwnerTenantRepository ownerTenants;
    @Autowired JoinRequestRepository joinRequests;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identity;

    @BeforeEach
    void setUp() {
        ownerTenants.deleteAll();
        joinRequests.deleteAll();
        memberships.deleteAll();
        units.deleteAll();
        complexes.deleteAll();
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256").subject("auth0|owner-tenant-admin")
                .audience(List.of("urbanguard-test"))
                .issuedAt(NOW.minusSeconds(60)).expiresAt(NOW.plusSeconds(600)).build());
        when(identity.currentUserId(TOKEN)).thenReturn(ADMIN);
    }

    @Test
    void registersAnOwnerAndReturnsCreatedResponse() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Censo");
        Unit unit = units.save(new Unit(complex, "101"));

        mvc.perform(post("/api/complexes/{complexId}/units/{unitId}/residents",
                        complex.getId(), unit.getId())
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(OWNER_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.unitId").value(unit.getId().toString()))
                .andExpect(jsonPath("$.unitIdentifier").value("101"))
                .andExpect(jsonPath("$.type").value("OWNER"))
                .andExpect(jsonPath("$.fullName").value("Ana Pérez"));

        List<OwnerTenant> saved = ownerTenants.findAll();
        assertThat(saved).hasSize(1);
        assertThat(saved.getFirst().getDocumento()).isEqualTo("123456789");
        assertThat(saved.getFirst().getEmail()).isEqualTo("ana@example.com");
        assertThat(saved.getFirst().isActive()).isTrue();
    }

    @Test
    void allowsSeveralTenantsButOnlyOneActiveOwnerPerUnit() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Varios");
        Unit unit = units.save(new Unit(complex, "201"));

        createResident(complex, unit, OWNER_BODY).andExpect(status().isCreated());
        createResident(complex, unit, TENANT_BODY).andExpect(status().isCreated());
        createResident(complex, unit, """
                {"type":"TENANT","nombres":"Luz","apellidos":"Díaz","documento":"555",
                 "email":"luz@example.com","telefono":"3005555555"}
                """).andExpect(status().isCreated());

        createResident(complex, unit, """
                {"type":"OWNER","nombres":"Otro","apellidos":"Dueño","documento":"777",
                 "email":"otro@example.com","telefono":"3007777777"}
                """)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("La unidad ya tiene un propietario activo"));

        assertThat(ownerTenants.findAll()).hasSize(3);
    }

    @Test
    void rejectsSameDocumentAndTypeInTheSameUnit() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Duplicado");
        Unit unit = units.save(new Unit(complex, "301"));

        createResident(complex, unit, TENANT_BODY).andExpect(status().isCreated());
        createResident(complex, unit, """
                {"type":"TENANT","nombres":"Carlos","apellidos":"Ruiz","documento":"987654321",
                 "email":"carlos2@example.com","telefono":"3007654322"}
                """)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Ya existe un residente con este documento y tipo en esta unidad"));

        assertThat(ownerTenants.findAll()).hasSize(1);
    }

    @Test
    void allowsSameDocumentWhenResidentTypeDiffers() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Tipos");
        Unit unit = units.save(new Unit(complex, "401"));

        createResident(complex, unit, OWNER_BODY).andExpect(status().isCreated());
        createResident(complex, unit, """
                {"type":"TENANT","nombres":"Ana","apellidos":"Pérez","documento":"123456789",
                 "email":"ana.tenant@example.com","telefono":"3001234568"}
                """).andExpect(status().isCreated());

        assertThat(ownerTenants.findAll()).hasSize(2);
    }

    @Test
    void rejectsUnknownUnitAndUnitFromAnotherComplex() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Uno");
        ResidentialComplex other = complexes.save(new ResidentialComplex(
                "Otro", "Calle 2", "Popayán", 1));
        Unit otherUnit = units.save(new Unit(other, "101"));

        mvc.perform(post("/api/complexes/{complexId}/units/{unitId}/residents",
                        complex.getId(), UUID.randomUUID())
                        .header("Authorization", "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(OWNER_BODY))
                .andExpect(status().isNotFound());

        createResident(complex, otherUnit, OWNER_BODY).andExpect(status().isNotFound());

        assertThat(ownerTenants.findAll()).isEmpty();
    }

    @Test
    void rejectsNonAdminsAndAdminsFromAnotherComplex() throws Exception {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(
                "Restringido", "Calle 1", "Popayán", 1));
        Unit unit = units.save(new Unit(complex, "101"));
        memberships.save(new Membership(ADMIN, complex, MembershipRole.RESIDENT, "101"));

        createResident(complex, unit, OWNER_BODY).andExpect(status().isForbidden());

        ResidentialComplex other = complexes.save(new ResidentialComplex(
                "Ajeno", "Calle 3", "Popayán", 1));
        memberships.save(new Membership(OTHER_ADMIN, other, MembershipRole.ADMIN, null));
        when(identity.currentUserId(TOKEN)).thenReturn(OTHER_ADMIN);

        createResident(complex, unit, OWNER_BODY).andExpect(status().isForbidden());

        assertThat(ownerTenants.findAll()).isEmpty();
    }

    @Test
    void validatesEveryFieldAndRejectsUnknownProperties() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Validación");
        Unit unit = units.save(new Unit(complex, "501"));

        List<String> invalidBodies = List.of(
                """
                {"nombres":"Ana","apellidos":"Pérez","documento":"123","email":"ana@example.com","telefono":"300"}
                """,
                """
                {"type":"INVALIDO","nombres":"Ana","apellidos":"Pérez","documento":"123","email":"ana@example.com","telefono":"300"}
                """,
                """
                {"type":"OWNER","nombres":" ","apellidos":"Pérez","documento":"123","email":"ana@example.com","telefono":"300"}
                """,
                """
                {"type":"OWNER","nombres":"Ana","apellidos":"","documento":"123","email":"ana@example.com","telefono":"300"}
                """,
                """
                {"type":"OWNER","nombres":"Ana","apellidos":"Pérez","documento":"","email":"ana@example.com","telefono":"300"}
                """,
                """
                {"type":"OWNER","nombres":"Ana","apellidos":"Pérez","documento":"12 3","email":"ana@example.com","telefono":"300"}
                """,
                """
                {"type":"OWNER","nombres":"Ana","apellidos":"Pérez","documento":"123","email":"no-es-email","telefono":"300"}
                """,
                """
                {"type":"OWNER","nombres":"Ana","apellidos":"Pérez","documento":"123","email":"ana@example.com","telefono":"abc"}
                """,
                """
                {"type":"OWNER","nombres":"Ana","apellidos":"Pérez","documento":"123","email":"ana@example.com","telefono":"300","extra":"x"}
                """);

        for (String body : invalidBodies) {
            createResident(complex, unit, body).andExpect(status().isBadRequest());
        }

        assertThat(ownerTenants.findAll()).isEmpty();
    }

    @Test
    void censusIncludesCensusResidentWithoutExposingPersonalData() throws Exception {
        ResidentialComplex complex = complexWithAdmin("Censo completo");
        Unit unit = units.save(new Unit(complex, "601"));
        createResident(complex, unit, OWNER_BODY).andExpect(status().isCreated());
        UUID residentId = ownerTenants.findAll().getFirst().getId();

        mvc.perform(get("/api/complexes/{complexId}/census", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].identifier").value("601"))
                .andExpect(jsonPath("$[0].residents.length()").value(1))
                .andExpect(jsonPath("$[0].residents[0].ownerTenantId").value(residentId.toString()))
                .andExpect(jsonPath("$[0].residents[0].fullName").value("Ana Pérez"))
                .andExpect(jsonPath("$[0].residents[0].type").value("OWNER"))
                .andExpect(jsonPath("$[0].residents[0].documento").doesNotExist())
                .andExpect(jsonPath("$[0].residents[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].residents[0].telefono").doesNotExist())
                .andExpect(content().string(not(containsString("123456789"))))
                .andExpect(content().string(not(containsString("ana@example.com"))))
                .andExpect(content().string(not(containsString("3001234567"))));
    }

    private org.springframework.test.web.servlet.ResultActions createResident(
            ResidentialComplex complex, Unit unit, String body) throws Exception {
        return mvc.perform(post("/api/complexes/{complexId}/units/{unitId}/residents",
                        complex.getId(), unit.getId())
                .header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResidentialComplex complexWithAdmin(String name) {
        ResidentialComplex complex = complexes.save(new ResidentialComplex(name, "Calle 1", "Popayán", 2));
        memberships.save(new Membership(ADMIN, complex, MembershipRole.ADMIN, null));
        return complex;
    }
}
