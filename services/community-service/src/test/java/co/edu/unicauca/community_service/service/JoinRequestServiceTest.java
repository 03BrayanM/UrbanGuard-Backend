package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.JoinRequest;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.JoinCodeRepository;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class JoinRequestServiceTest {

    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID APPLICANT_ID = UUID.randomUUID();
    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final String JWT = "admin-jwt";
    private static final String AUTH0_SUB = "auth0|applicant123";

    @Mock
    private JoinCodeRepository joinCodes;
    @Mock
    private JoinCodeHasher hasher;
    @Mock
    private ResidentialComplexRepository complexes;
    @Mock
    private UnitRepository units;
    @Mock
    private JoinRequestRepository requests;
    @Mock
    private MembershipRepository memberships;
    @Mock
    private IdentityClient identity;
    @Mock
    private JoinRequestTransaction transaction;

    private JoinRequestService service;

    @BeforeEach
    void setUp() {
        service = new JoinRequestService(
                joinCodes, hasher, complexes, units, requests, memberships, identity, transaction);
    }

    @Test
    void apruebaSolicitudConSincronizacionCompletaExitosa() {
        ResidentialComplex complex = new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit);
        JoinRequest approved = new JoinRequest(APPLICANT_ID, complex, unit);
        approved.approve(ADMIN_ID);

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRole(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.approve(REQUEST_ID, ADMIN_ID)).thenReturn(approved);
        when(identity.getUser(APPLICANT_ID)).thenReturn(
                new IdentityClient.UserDetails(AUTH0_SUB, "test@example.com", "Juan", "Pérez", "300", true, null, null));
        when(requests.save(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        JoinRequest result = service.approve(REQUEST_ID, JWT, "admin_sub");

        assertThat(result).isNotNull();
        assertThat(result.isOrganizationSyncPending()).isFalse();
        assertThat(result.isRoleSyncPending()).isFalse();
        verify(identity).addOrganizationMember("org_test123", AUTH0_SUB);
    }

    @Test
    void apruebaSolicitudYMarcaPendienteSiIdentityServicioFalla() {
        ResidentialComplex complex = new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit);
        JoinRequest approved = new JoinRequest(APPLICANT_ID, complex, unit);
        approved.approve(ADMIN_ID);

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRole(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.approve(REQUEST_ID, ADMIN_ID)).thenReturn(approved);
        when(identity.getUser(APPLICANT_ID))
                .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de identidad no disponible"));
        when(requests.save(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        JoinRequest result = service.approve(REQUEST_ID, JWT, "admin_sub");

        assertThat(result).isNotNull();
        assertThat(result.isOrganizationSyncPending()).isTrue();
        assertThat(result.isRoleSyncPending()).isTrue();
    }

    @Test
    void apruebaSolicitudYMarcaFallaSiConjuntoNoTieneOrgAuth0() {
        ResidentialComplex complexWithoutOrg = new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Sin Org", "Calle 1", "Popayán", 10, null);
        Unit unit = new Unit(complexWithoutOrg, "101");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complexWithoutOrg, unit);
        JoinRequest approved = new JoinRequest(APPLICANT_ID, complexWithoutOrg, unit);
        approved.approve(ADMIN_ID);

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRole(ADMIN_ID, complexWithoutOrg.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.approve(REQUEST_ID, ADMIN_ID)).thenReturn(approved);
        when(identity.getUser(APPLICANT_ID)).thenReturn(
                new IdentityClient.UserDetails(AUTH0_SUB, "test@example.com", "Juan", "Pérez", "300", true, null, null));
        when(requests.save(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        JoinRequest result = service.approve(REQUEST_ID, JWT, "admin_sub");

        assertThat(result.isOrganizationSyncPending()).isTrue();
        verify(identity, never()).addOrganizationMember(any(), any());
    }

    @Test
    void lanzaForbiddenSiAdminNoTieneAlcanceEnConjunto() {
        ResidentialComplex complex = new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit);

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRole(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(false);

        assertThatThrownBy(() -> service.approve(REQUEST_ID, JWT, "admin_sub"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void toResponseUsaSnapshotCuandoExiste() {
        ResidentialComplex complex = new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, unit, "María López", "maria@example.com");

        var response = service.toResponse(request);

        assertThat(response.applicantName()).isEqualTo("María López");
        assertThat(response.applicantEmail()).isEqualTo("maria@example.com");
        verify(identity, never()).getUser(any());
    }

    @Test
    void toResponseEnriqueceDesdeIdentityCuandoNoHaySnapshot() {
        ResidentialComplex complex = new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, unit);
        when(identity.getUser(APPLICANT_ID)).thenReturn(
                new IdentityClient.UserDetails(AUTH0_SUB, "test@example.com", "Juan", "Pérez", "300", true, null, null));

        var response = service.toResponse(request);

        assertThat(response.applicantName()).isEqualTo("Juan Pérez");
        assertThat(response.applicantEmail()).isEqualTo("test@example.com");
    }

    @Test
    void toResponseNuncaDevuelveUuidComoNombre() {
        ResidentialComplex complex = new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, unit);
        when(identity.getUser(APPLICANT_ID)).thenThrow(
                new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Servicio de identidad no disponible"));

        var response = service.toResponse(request);

        assertThat(response.applicantName()).isEqualTo("Usuario");
        assertThat(response.applicantEmail()).isEqualTo("");
    }

    @Test
    void createCapturaNombreYEmailDeLosClaimsDelJwt() {
        ResidentialComplex complex = new ResidentialComplex(
                UUID.randomUUID(), "Conjunto Test", "Calle 1", "Popayán", 10, "org_test123");
        Unit unit = new Unit(complex, "101");
        org.springframework.security.oauth2.jwt.Jwt jwt = org.springframework.security.oauth2.jwt.Jwt
                .withTokenValue("token")
                .header("alg", "none")
                .claim("https://urbanguard.com/name", "Ana Lucía")
                .claim("email", "ana@example.com")
                .build();

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId())).thenReturn(Optional.empty());
        when(requests.existsByUserIdAndComplex_IdAndStatus(APPLICANT_ID, complex.getId(),
                co.edu.unicauca.community_service.entity.JoinRequestStatus.PENDING)).thenReturn(false);
        when(requests.saveAndFlush(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        JoinRequest saved = service.create(new co.edu.unicauca.community_service.dto.request.CreateJoinRequest(
                complex.getId(), unit.getId()), jwt);

        assertThat(saved.getApplicantName()).isEqualTo("Ana Lucía");
        assertThat(saved.getApplicantEmail()).isEqualTo("ana@example.com");
    }
}
