package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreateJoinRequest;
import co.edu.unicauca.community_service.dto.response.CommunityMeResponse;
import co.edu.unicauca.community_service.entity.JoinCode;
import co.edu.unicauca.community_service.entity.JoinRequest;
import co.edu.unicauca.community_service.entity.JoinRequestStatus;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.messaging.JoinRequestDecisionPublisher;
import co.edu.unicauca.community_service.repository.JoinCodeRepository;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import co.edu.unicauca.community_service.service.JoinCodeHasher;
import co.edu.unicauca.community_service.service.JoinRequestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Testcontainers
@ActiveProfiles("prototype")
class JoinRequestApprovalPostgresTests {
    private static final UUID ADMIN_ID = UUID.fromString("d4f586ba-f28b-44ac-8a72-1599d7708fcc");
    private static final UUID APPLICANT_ID = UUID.fromString("e3584107-6883-4077-862d-06414a8f6f4c");
    private static final String ORG_ID = "org_regresion_123";
    private static final String SUB = "auth0|juan-regresion";
    private static final String ADMIN_TOKEN = "aprobacion-admin-jwt";
    private static final String ME_TOKEN = "me-solicitante-jwt";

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

    @Autowired ResidentialComplexRepository complexes;
    @Autowired UnitRepository units;
    @Autowired MembershipRepository memberships;
    @Autowired JoinRequestRepository requests;
    @Autowired JoinCodeRepository joinCodes;
    @Autowired JoinCodeHasher hasher;
    @Autowired JoinRequestService service;
    @Autowired JdbcTemplate jdbc;

    @MockitoBean JwtDecoder jwtDecoder;
    @MockitoBean IdentityClient identity;
    @MockitoBean JoinRequestDecisionPublisher decisions;

    @BeforeEach
    void clean() {
        requests.deleteAll();
        joinCodes.deleteAll();
        memberships.deleteAll();
        units.deleteAll();
        complexes.deleteAll();
        org.mockito.Mockito.reset(jwtDecoder, identity, decisions);
    }

    @Test
    void crearSolicitudPersisteElJoinCodeUsado() {
        ResidentialComplex complex = complexes.save(
                new ResidentialComplex(UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, ORG_ID));
        Unit unit = units.save(new Unit(complex, "101"));
        JoinCode code = joinCodes.saveAndFlush(new JoinCode(complex, hasher.hash("K7M3PX"), Instant.now()));
        Jwt jwt = Jwt.withTokenValue("create-jwt").header("alg", "none")
                .claim("email", "ana@example.com")
                .build();
        when(identity.currentUserId("create-jwt")).thenReturn(APPLICANT_ID);

        JoinRequest created = service.create(
                new CreateJoinRequest(complex.getId(), unit.getId(), "k7m3px"), jwt);

        assertThat(created.getJoinCode().getId()).isEqualTo(code.getId());
        assertThat(jdbc.queryForObject(
                "SELECT join_code_id FROM join_requests WHERE id = ?", UUID.class, created.getId()))
                .isEqualTo(code.getId());
    }

    @Test
    void aprobacionConEntidadesLazyEnPostgresSincronizaSinLazyInitialization() {
        ResidentialComplex complex = complexes.save(
                new ResidentialComplex(UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, ORG_ID));
        Unit unit = units.save(new Unit(complex, "101"));
        memberships.save(new Membership(ADMIN_ID, complex, MembershipRole.ADMIN, null));
        JoinRequest pending = requests.saveAndFlush(new JoinRequest(APPLICANT_ID, complex, unit));

        when(identity.currentUserId(ADMIN_TOKEN)).thenReturn(ADMIN_ID);
        when(identity.getUser(APPLICANT_ID))
                .thenReturn(new IdentityClient.UserDetails(SUB, "juan@example.com", "Juan", "Pérez", "300", true, null, null));

        JoinRequest result = service.approve(pending.getId(), ADMIN_TOKEN, "admin_sub");

        assertThat(result.getStatus()).isEqualTo(JoinRequestStatus.APPROVED);
        assertThat(result.isRoleSyncPending()).isFalse();
        assertThat(result.isOrganizationSyncPending()).isFalse();
        assertThat(result.getRoleSyncError()).isNull();
        verify(identity).addOrganizationMember(ORG_ID, SUB);
        verify(decisions).publishApproved(complex.getId(), pending.getId(), APPLICANT_ID, "Conjunto Test");

        JoinRequest reloaded = requests.findById(pending.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(JoinRequestStatus.APPROVED);
        assertThat(reloaded.isRoleSyncPending()).isFalse();
        assertThat(reloaded.isOrganizationSyncPending()).isFalse();
    }

    @Test
    void meReintentaOrgSyncPendienteSobreSolicitudAprobadaSinLazyInitialization() {
        ResidentialComplex complex = complexes.save(
                new ResidentialComplex(UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, ORG_ID));
        Unit unit = units.save(new Unit(complex, "101"));
        memberships.save(new Membership(APPLICANT_ID, complex, MembershipRole.RESIDENT, "101"));
        JoinRequest approved = requests.saveAndFlush(new JoinRequest(APPLICANT_ID, complex, unit));
        approved.approve(ADMIN_ID);
        approved.markOrganizationSyncFailure("fallo previo");
        // Solo marcamos fallo de org; rol ya no se promueve via me()
        requests.saveAndFlush(approved);

        when(identity.currentUserId(ME_TOKEN)).thenReturn(APPLICANT_ID);
        when(identity.getUser(APPLICANT_ID))
                .thenReturn(new IdentityClient.UserDetails(SUB, "juan@example.com", "Juan", "Pérez", "300", true, null, null));

        CommunityMeResponse me = service.me(ME_TOKEN, SUB);

        assertThat(me.memberships()).hasSize(1);
        assertThat(me.memberships().getFirst().role()).isEqualTo(MembershipRole.RESIDENT);
        assertThat(me.pendingRequests()).isEmpty();
        assertThat(me.tokenRefreshRequired()).isFalse();
        verify(identity, never()).promoteRole(any(), any());
        verify(identity).addOrganizationMember(ORG_ID, SUB);

        JoinRequest reloaded = requests.findById(approved.getId()).orElseThrow();
        assertThat(reloaded.isOrganizationSyncPending()).isFalse();
    }
}