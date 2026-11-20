package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreateJoinRequest;
import co.edu.unicauca.community_service.dto.response.ComplexLookupResponse;
import co.edu.unicauca.community_service.dto.response.CommunityMeResponse;
import co.edu.unicauca.community_service.dto.response.UnitLookupResponse;
import co.edu.unicauca.community_service.entity.JoinCode;
import co.edu.unicauca.community_service.entity.JoinCodeStatus;
import co.edu.unicauca.community_service.entity.JoinRequest;
import co.edu.unicauca.community_service.entity.JoinRequestStatus;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.messaging.JoinRequestCreatedPublisher;
import co.edu.unicauca.community_service.messaging.JoinRequestDecisionPublisher;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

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
    @Mock
    private JoinRequestDecisionPublisher decisions;
    @Mock
    private JoinRequestCreatedPublisher createdPublisher;

    private JoinRequestService service;

    @BeforeEach
    void setUp() {
        service = new JoinRequestService(
                joinCodes, hasher, complexes, units, requests, memberships, identity, transaction, decisions,
                createdPublisher);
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
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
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
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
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
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complexWithoutOrg.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.approve(REQUEST_ID, ADMIN_ID)).thenReturn(approved);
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
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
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
        stubActiveCode(complex);

        JoinRequest saved = service.create(new CreateJoinRequest(
                complex.getId(), unit.getId(), "XYZ123"), jwt);

        assertThat(saved.getApplicantName()).isEqualTo("Ana Lucía");
        assertThat(saved.getApplicantEmail()).isEqualTo("ana@example.com");
    }

    @Test
    void createShouldAcceptValidJoinCodeAndLinkTheRequestToIt() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinCode code = stubActiveCode(complex);
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId())).thenReturn(Optional.empty());
        when(requests.existsByUserIdAndComplex_IdAndStatus(APPLICANT_ID, complex.getId(), JoinRequestStatus.PENDING))
                .thenReturn(false);
        when(requests.saveAndFlush(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        JoinRequest saved = service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "  xyz123  "), jwt);

        assertThat(saved.getUnit().getId()).isEqualTo(unit.getId());
        assertThat(saved.getJoinCode()).isSameAs(code);
        verify(hasher).hash("XYZ123");
    }

    @Test
    void createShouldRejectMissingOrBlankJoinCode() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));

        for (String codigo : java.util.Arrays.asList(null, "", "   ")) {
            assertThatThrownBy(() -> service.create(
                    new CreateJoinRequest(complex.getId(), unit.getId(), codigo), jwt))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Código de vinculación inválido")
                    .satisfies(ex -> assertThat(((ApiException) ex).getStatus())
                            .isEqualTo(HttpStatus.BAD_REQUEST));
        }
        verifyNoInteractions(hasher);
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void createShouldRejectInvalidJoinCode() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinCode code = new JoinCode(complex, "hash-abc", Instant.now());
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(hasher.hash("WRONG1")).thenReturn("hash-other");
        when(joinCodes.findByComplex_IdAndStatus(complex.getId(), JoinCodeStatus.ACTIVE))
                .thenReturn(Optional.of(code));

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "wrong1"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Código de vinculación inválido")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void createShouldRejectExpiredJoinCode() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinCode expired = new JoinCode(complex, "hash-abc", Instant.now().minusSeconds(3600));
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(hasher.hash("XYZ123")).thenReturn("hash-abc");
        when(joinCodes.findByComplex_IdAndStatus(complex.getId(), JoinCodeStatus.ACTIVE))
                .thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "xyz123"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Código de vinculación inválido")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void createShouldRejectRevokedJoinCode() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(hasher.hash("XYZ123")).thenReturn("hash-abc");
        when(joinCodes.findByComplex_IdAndStatus(complex.getId(), JoinCodeStatus.ACTIVE))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "xyz123"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Código de vinculación inválido")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void createShouldRejectCodeFromAnotherComplexWithTheSameGenericMessage() {
        ResidentialComplex target = complexWithOrg("Conjunto Test", "org_test123");
        ResidentialComplex other = complexWithOrg("Otro Conjunto", "org_other");
        Unit unit = new Unit(target, "101");
        JoinCode targetCode = new JoinCode(target, "hash-target", Instant.now());
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(target.getId())).thenReturn(Optional.of(target));
        when(units.findByIdAndComplex_Id(unit.getId(), target.getId())).thenReturn(Optional.of(unit));
        when(hasher.hash("OTHER1")).thenReturn(new JoinCode(other, "hash-other", Instant.now()).getCodeHash());
        when(joinCodes.findByComplex_IdAndStatus(target.getId(), JoinCodeStatus.ACTIVE))
                .thenReturn(Optional.of(targetCode));

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(target.getId(), unit.getId(), "other1"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessage("Código de vinculación inválido")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void createShouldRejectMalformedJoinCode() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(hasher.hash("AB"))
                .thenThrow(new IllegalArgumentException("Formato de código de vinculación inválido"));

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "ab"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Formato de código inválido")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(requests, never()).saveAndFlush(any());
    }

    // ---- lookup ----

    @Test
    void lookupShouldReturnComplexWithItsUnitsWhenCodeIsActiveAndHashMatches() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinCode code = new JoinCode(complex, "hash-abc", Instant.now());

        when(hasher.hash("XYZ123")).thenReturn("hash-abc");
        when(joinCodes.findAll()).thenReturn(List.of(code));
        when(units.findAllByComplex_IdOrderByIdentifier(complex.getId()))
                .thenReturn(List.of(new Unit(complex, "101"), new Unit(complex, "102")));

        ComplexLookupResponse response = service.lookup("  xyz123  ");

        assertThat(response.id()).isEqualTo(complex.getId());
        assertThat(response.name()).isEqualTo("Conjunto Test");
        assertThat(response.units()).extracting(UnitLookupResponse::identifier)
                .containsExactly("101", "102");
        verify(hasher).hash("XYZ123");
    }

    @Test
    void lookupShouldMatchPersistedHashIgnoringSurroundingWhitespace() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinCode code = new JoinCode(complex, "  hash-abc  ", Instant.now());

        when(hasher.hash("CODE")).thenReturn("hash-abc");
        when(joinCodes.findAll()).thenReturn(List.of(code));
        when(units.findAllByComplex_IdOrderByIdentifier(complex.getId())).thenReturn(List.of());

        assertThat(service.lookup("code").units()).isEmpty();
    }

    @Test
    void lookupShouldThrowNotFoundWhenThereAreNoJoinCodes() {
        when(joinCodes.findAll()).thenReturn(List.of());

        assertThatThrownBy(() -> service.lookup("ANY"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Código de conjunto inválido")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(units, never()).findAllByComplex_IdOrderByIdentifier(any());
    }

    @Test
    void lookupShouldReturnBadRequestWhenCodeFormatIsInvalid() {
        when(hasher.hash("AB"))
                .thenThrow(new IllegalArgumentException("Formato de código de vinculación inválido"));

        assertThatThrownBy(() -> service.lookup("ab"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Formato de código inválido")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(joinCodes, never()).findAll();
    }

    @Test
    void lookupShouldThrowNotFoundWhenCodeIsRevoked() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinCode code = new JoinCode(complex, "hash-abc", Instant.now());
        code.revoke(Instant.now());

        when(joinCodes.findAll()).thenReturn(List.of(code));

        assertThatThrownBy(() -> service.lookup("ANY"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void lookupShouldThrowNotFoundWhenCodeIsExpired() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinCode code = new JoinCode(complex, "hash-abc", Instant.now().minus(2, ChronoUnit.HOURS));

        when(joinCodes.findAll()).thenReturn(List.of(code));

        assertThatThrownBy(() -> service.lookup("ANY"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void lookupShouldThrowNotFoundWhenHashDoesNotMatch() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinCode code = new JoinCode(complex, "hash-abc", Instant.now());

        when(hasher.hash("OTHER")).thenReturn("hash-xyz");
        when(joinCodes.findAll()).thenReturn(List.of(code));

        assertThatThrownBy(() -> service.lookup("OTHER"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    // ---- create ----

    @Test
    void createShouldThrowNotFoundWhenComplexDoesNotExist() {
        UUID complexId = UUID.randomUUID();
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complexId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(
                new CreateJoinRequest(complexId, UUID.randomUUID(), "XYZ123"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Conjunto no encontrado")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void createShouldThrowNotFoundWhenUnitDoesNotBelongToComplex() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        UUID unitId = UUID.randomUUID();
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unitId, complex.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(complex.getId(), unitId, "XYZ123"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Unidad no pertenece al conjunto")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void createShouldThrowConflictWhenUserAlreadyHasMembershipInThatComplex() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId()))
                .thenReturn(Optional.of(new Membership(APPLICANT_ID, complex, MembershipRole.ADMIN, "Torre A")));
        stubActiveCode(complex);

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "XYZ123"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("ya tiene una vinculación")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void createShouldThrowConflictWhenPendingRequestAlreadyExists() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId())).thenReturn(Optional.empty());
        when(requests.existsByUserIdAndComplex_IdAndStatus(APPLICANT_ID, complex.getId(), JoinRequestStatus.PENDING))
                .thenReturn(true);
        stubActiveCode(complex);

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "XYZ123"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("ya tiene una vinculación")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void createShouldTranslateUniqueConstraintViolationIntoConflict() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        Jwt jwt = jwtWithClaims("Ana", "ana@example.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId())).thenReturn(Optional.empty());
        when(requests.existsByUserIdAndComplex_IdAndStatus(APPLICANT_ID, complex.getId(), JoinRequestStatus.PENDING))
                .thenReturn(false);
        when(requests.saveAndFlush(any(JoinRequest.class)))
                .thenThrow(new DataIntegrityViolationException("uq_join_requests_pending_user_complex"));
        stubActiveCode(complex);

        assertThatThrownBy(() -> service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "XYZ123"), jwt))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("La solicitud ya existe")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void createShouldFallBackToStandardNameClaimWhenUrbanGuardClaimIsBlank() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none")
                .claim("https://urbanguard.com/name", "   ")
                .claim("name", "Ana Fallback")
                .claim("email", "ana@example.com")
                .build();

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId())).thenReturn(Optional.empty());
        when(requests.existsByUserIdAndComplex_IdAndStatus(APPLICANT_ID, complex.getId(), JoinRequestStatus.PENDING))
                .thenReturn(false);
        when(requests.saveAndFlush(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));
        stubActiveCode(complex);

        JoinRequest saved = service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "XYZ123"), jwt);

        assertThat(saved.getApplicantName()).isEqualTo("Ana Fallback");
    }

    @Test
    void createShouldPersistRequestWithNullSnapshotWhenNoNameClaimExists() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none")
                .claim("email", "ana@example.com")
                .build();

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId())).thenReturn(Optional.empty());
        when(requests.existsByUserIdAndComplex_IdAndStatus(APPLICANT_ID, complex.getId(), JoinRequestStatus.PENDING))
                .thenReturn(false);
        when(requests.saveAndFlush(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));
        stubActiveCode(complex);

        JoinRequest saved = service.create(new CreateJoinRequest(complex.getId(), unit.getId(), "XYZ123"), jwt);

        assertThat(saved.getApplicantName()).isNull();
        assertThat(saved.getApplicantEmail()).isEqualTo("ana@example.com");
        assertThat(saved.getStatus()).isEqualTo(JoinRequestStatus.PENDING);
    }

    // ---- listForAdmin ----

    @Test
    void listForAdminShouldNormalizeStatusAndMapScopedRequests() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"),
                "Ana Snapshot", "ana@example.com");

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findForAdmin(JoinRequestStatus.PENDING, ADMIN_ID)).thenReturn(List.of(request));

        var result = service.listForAdmin("pending", JWT);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo(request.getId());
        assertThat(result.get(0).applicantName()).isEqualTo("Ana Snapshot");
        assertThat(result.get(0).status()).isEqualTo(JoinRequestStatus.PENDING);
    }

    @Test
    void listForAdminShouldReturnEmptyListWhenAdminHasNoScopedRequests() {
        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findForAdmin(JoinRequestStatus.APPROVED, ADMIN_ID)).thenReturn(List.of());

        assertThat(service.listForAdmin("APPROVED", JWT)).isEmpty();
    }

    @Test
    void listForAdminShouldThrowBadRequestWhenStatusIsNotSupported() {
        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);

        assertThatThrownBy(() -> service.listForAdmin("CANCELLED", JWT))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Estado no soportado")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(requests, never()).findForAdmin(any(), any());
    }

    // ---- reject ----

    @Test
    void rejectShouldThrowNotFoundWhenRequestDoesNotExist() {
        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.reject(REQUEST_ID, JWT, "Fuera de cobertura"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Solicitud no encontrada")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void rejectShouldThrowForbiddenWhenAdminHasNoScopeOnTheComplex() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(false);

        assertThatThrownBy(() -> service.reject(REQUEST_ID, JWT, "No soy admin"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("no tiene alcance")
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(transaction, never()).reject(any(), any(), any());
    }

    @Test
    void rejectShouldDelegateToTransactionAndReturnRejectedRequest() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        JoinRequest rejected = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        rejected.reject(ADMIN_ID, "Documentación incompleta");

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.reject(REQUEST_ID, ADMIN_ID, "Documentación incompleta")).thenReturn(rejected);

        JoinRequest result = service.reject(REQUEST_ID, JWT, "Documentación incompleta");

        assertThat(result.getStatus()).isEqualTo(JoinRequestStatus.REJECTED);
        verify(transaction).reject(REQUEST_ID, ADMIN_ID, "Documentación incompleta");
    }

    @Test
    void rejectShouldAcceptNullReason() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        JoinRequest rejected = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        rejected.reject(ADMIN_ID, null);

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.reject(REQUEST_ID, ADMIN_ID, null)).thenReturn(rejected);

        assertThat(service.reject(REQUEST_ID, JWT, null).getStatus()).isEqualTo(JoinRequestStatus.REJECTED);
    }

    // ---- approve: applicant's previous memberships ----

    @Test
    void approveShouldStillApproveWhenApplicantAlreadyHasAResidentOrAdminMembership() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        JoinRequest approved = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        approved.approve(ADMIN_ID);

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.approve(REQUEST_ID, ADMIN_ID)).thenReturn(approved);
        when(identity.getUser(APPLICANT_ID)).thenReturn(userDetails());
        when(requests.save(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        assertThat(service.approve(REQUEST_ID, JWT, "admin_sub").getStatus())
                .isEqualTo(JoinRequestStatus.APPROVED);
        verify(identity).addOrganizationMember("org_test123", AUTH0_SUB);
    }

    // ---- me ----

    @Test
    void meShouldSyncPendingOrganizationOnFirstRead() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        request.approve(ADMIN_ID);

        when(identity.currentUserId(JWT)).thenReturn(APPLICANT_ID);
        when(requests.findForUser(APPLICANT_ID)).thenReturn(List.of(request));
        when(memberships.findAllActiveWithComplexByUserId(APPLICANT_ID)).thenReturn(List.of());
        when(identity.getUser(APPLICANT_ID)).thenReturn(userDetails());

        CommunityMeResponse response = service.me(JWT, AUTH0_SUB);

        verify(identity, never()).promoteRole(any(), any());
        verify(identity).addOrganizationMember("org_test123", AUTH0_SUB);
        assertThat(request.isRoleSyncPending()).isFalse();
        assertThat(request.isOrganizationSyncPending()).isFalse();
        assertThat(request.getRoleSyncError()).isNull();
        assertThat(response.memberships()).isEmpty();
        assertThat(response.pendingRequests()).isEmpty();
        assertThat(response.tokenRefreshRequired()).isFalse();
    }

    @Test
    void meShouldNotAttemptRolePromotionEvenWhenRoleSyncIsPending() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        request.approve(ADMIN_ID);
        request.markOrganizationSynchronized();
        // roleSyncPending sigue en true porque ya no se promueve el rol

        when(identity.currentUserId(JWT)).thenReturn(APPLICANT_ID);
        when(requests.findForUser(APPLICANT_ID)).thenReturn(List.of(request));
        when(memberships.findAllActiveWithComplexByUserId(APPLICANT_ID)).thenReturn(List.of());

        CommunityMeResponse response = service.me(JWT, AUTH0_SUB);

        verify(identity, never()).promoteRole(any(), any());
        assertThat(response.tokenRefreshRequired()).isFalse();
    }

    @Test
    void meShouldMarkOrganizationSyncFailureWhenComplexHasNoAuth0Organization() {
        ResidentialComplex complex = complexWithOrg("Conjunto Sin Org", null);
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        request.approve(ADMIN_ID);
        request.markRoleSynchronized();

        when(identity.currentUserId(JWT)).thenReturn(APPLICANT_ID);
        when(requests.findForUser(APPLICANT_ID)).thenReturn(List.of(request));
        when(memberships.findAllActiveWithComplexByUserId(APPLICANT_ID)).thenReturn(List.of());
        when(identity.getUser(APPLICANT_ID)).thenReturn(userDetails());

        service.me(JWT, AUTH0_SUB);

        assertThat(request.isOrganizationSyncPending()).isTrue();
        assertThat(request.isRoleSyncPending()).isFalse();
        verify(identity, never()).addOrganizationMember(anyString(), anyString());
    }

    @Test
    void meShouldMarkOrganizationSyncFailureWhenIdentityLookupFails() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        request.approve(ADMIN_ID);
        request.markRoleSynchronized();

        when(identity.currentUserId(JWT)).thenReturn(APPLICANT_ID);
        when(requests.findForUser(APPLICANT_ID)).thenReturn(List.of(request));
        when(memberships.findAllActiveWithComplexByUserId(APPLICANT_ID)).thenReturn(List.of());
        when(identity.getUser(APPLICANT_ID))
                .thenThrow(new ApiException(HttpStatus.BAD_GATEWAY, "Identity caído"));

        service.me(JWT, AUTH0_SUB);

        assertThat(request.isOrganizationSyncPending()).isTrue();
        assertThat(request.isRoleSyncPending()).isFalse();
        verify(identity, never()).addOrganizationMember(anyString(), anyString());
    }

    @Test
    void meShouldReturnOnlyPendingRequestsAndResolveSummaryUnitLabels() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit, "Ana Snapshot", "ana@example.com");
        JoinRequest approved = new JoinRequest(APPLICANT_ID, complex, unit);
        approved.approve(ADMIN_ID);
        approved.markRoleSynchronized();
        approved.markOrganizationSynchronized();

        Membership withUnitReference = new Membership(APPLICANT_ID, complex, MembershipRole.RESIDENT, "101");
        withUnitReference.setUnitReference(unit);
        Membership withoutUnitReference = new Membership(ADMIN_ID, complex, MembershipRole.ADMIN, "Torre A");

        when(identity.currentUserId(JWT)).thenReturn(APPLICANT_ID);
        when(requests.findForUser(APPLICANT_ID)).thenReturn(List.of(pending, approved));
        when(memberships.findAllActiveWithComplexByUserId(APPLICANT_ID))
                .thenReturn(List.of(withUnitReference, withoutUnitReference));

        CommunityMeResponse response = service.me(JWT, AUTH0_SUB);

        assertThat(response.pendingRequests()).hasSize(1);
        assertThat(response.pendingRequests().get(0).id()).isEqualTo(pending.getId());
        assertThat(response.memberships()).extracting(m -> m.role())
                .containsExactly(MembershipRole.RESIDENT, MembershipRole.ADMIN);
        assertThat(response.memberships()).extracting(m -> m.unit())
                .containsExactly("101", "Torre A");
        assertThat(response.tokenRefreshRequired()).isFalse();
    }

    @Test
    void meShouldReturnEmptyStateWhenUserHasNoMembershipsNorRequests() {
        when(identity.currentUserId(JWT)).thenReturn(APPLICANT_ID);
        when(requests.findForUser(APPLICANT_ID)).thenReturn(List.of());
        when(memberships.findAllActiveWithComplexByUserId(APPLICANT_ID)).thenReturn(List.of());

        CommunityMeResponse response = service.me(JWT, AUTH0_SUB);

        assertThat(response.memberships()).isEmpty();
        assertThat(response.pendingRequests()).isEmpty();
        assertThat(response.tokenRefreshRequired()).isFalse();
        verify(identity, never()).promoteRole(anyString(), anyString());
        verify(identity, never()).getUser(any());
    }

    // ---- toResponse fallbacks ----

    @Test
    void toResponseShouldUseGenericNameWhenIdentityHasNoNameParts() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"));
        when(identity.getUser(APPLICANT_ID)).thenReturn(
                new IdentityClient.UserDetails(AUTH0_SUB, null, null, null, null, true, null, null));

        var response = service.toResponse(request);

        assertThat(response.applicantName()).isEqualTo("Usuario");
        assertThat(response.applicantEmail()).isEmpty();
    }

    @Test
    void toResponseShouldEnrichOnlyTheEmailWhenSnapshotNameIsPresent() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"),
                "Ana Snapshot", null);
        when(identity.getUser(APPLICANT_ID)).thenReturn(
                new IdentityClient.UserDetails(AUTH0_SUB, "ana@example.com", "Otro", "Nombre", "300", true, null, null));

        var response = service.toResponse(request);

        assertThat(response.applicantName()).isEqualTo("Ana Snapshot");
        assertThat(response.applicantEmail()).isEqualTo("ana@example.com");
    }

    @Test
    void toResponseShouldIgnoreBlankEmailReturnedByIdentity() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        JoinRequest request = new JoinRequest(APPLICANT_ID, complex, new Unit(complex, "101"),
                "Ana Snapshot", null);
        when(identity.getUser(APPLICANT_ID)).thenReturn(
                new IdentityClient.UserDetails(AUTH0_SUB, "   ", "Otro", "Nombre", "300", true, null, null));

        var response = service.toResponse(request);

        assertThat(response.applicantEmail()).isEmpty();
    }

    // ---- notificación de la decisión (feedback al solicitante) ----

    @Test
    void aprobarPublicaLaNotificacionAlSolicitante() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit);
        JoinRequest approved = new JoinRequest(APPLICANT_ID, complex, unit);
        approved.approve(ADMIN_ID);

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.approve(REQUEST_ID, ADMIN_ID)).thenReturn(approved);
        when(identity.getUser(APPLICANT_ID)).thenReturn(userDetails());
        when(requests.save(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));

        service.approve(REQUEST_ID, JWT, "admin_sub");

        verify(decisions).publishApproved(
                complex.getId(), approved.getId(), APPLICANT_ID, "Conjunto Test");
    }

    @Test
    void rechazarPublicaLaNotificacionAlSolicitanteConElMotivo() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit);
        JoinRequest rejected = new JoinRequest(APPLICANT_ID, complex, unit);
        rejected.reject(ADMIN_ID, "La unidad no coincide");

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.reject(REQUEST_ID, ADMIN_ID, "La unidad no coincide")).thenReturn(rejected);

        service.reject(REQUEST_ID, JWT, "La unidad no coincide");

        verify(decisions).publishRejected(
                complex.getId(), rejected.getId(), APPLICANT_ID, "Conjunto Test", "La unidad no coincide");
    }

    @Test
    void unFalloAlPublicarLaNotificacionNoRompeLaAprobacion() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinRequest pending = new JoinRequest(APPLICANT_ID, complex, unit);
        JoinRequest approved = new JoinRequest(APPLICANT_ID, complex, unit);
        approved.approve(ADMIN_ID);

        when(identity.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(pending));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, complex.getId(), MembershipRole.ADMIN))
                .thenReturn(true);
        when(transaction.approve(REQUEST_ID, ADMIN_ID)).thenReturn(approved);
        when(identity.getUser(APPLICANT_ID)).thenReturn(userDetails());
        when(requests.save(any(JoinRequest.class))).thenAnswer(i -> i.getArgument(0));
        doThrow(new IllegalStateException("broker caído"))
                .when(decisions).publishApproved(any(), any(), any(), any());

        JoinRequest result = service.approve(REQUEST_ID, JWT, "admin_sub");

        assertThat(result.getStatus()).isEqualTo(JoinRequestStatus.APPROVED);
    }

    @Test
    void crearSolicitudNotificaAlAdminConUnidad() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "Torre B - 401");
        JoinCode code = stubActiveCode(complex);
        JoinRequest persisted = new JoinRequest(APPLICANT_ID, complex, unit, code, "Ana", "ana@test.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId())).thenReturn(Optional.empty());
        when(requests.existsByUserIdAndComplex_IdAndStatus(APPLICANT_ID, complex.getId(), JoinRequestStatus.PENDING))
                .thenReturn(false);
        when(requests.saveAndFlush(any(JoinRequest.class))).thenReturn(persisted);

        JoinRequest created = service.create(
                new CreateJoinRequest(complex.getId(), unit.getId(), "XYZ123"),
                jwtWithClaims("Ana", "ana@test.com"));

        assertThat(created).isSameAs(persisted);
        verify(createdPublisher).publish(
                org.mockito.ArgumentMatchers.eq(complex.getId()),
                org.mockito.ArgumentMatchers.eq(persisted.getId()),
                org.mockito.ArgumentMatchers.eq("Torre B - 401"),
                any(Instant.class));
    }

    @Test
    void falloAlNotificarCreacionDeSolicitudNoRompeLaCreacion() {
        ResidentialComplex complex = complexWithOrg("Conjunto Test", "org_test123");
        Unit unit = new Unit(complex, "101");
        JoinCode code = stubActiveCode(complex);
        JoinRequest persisted = new JoinRequest(APPLICANT_ID, complex, unit, code, "Ana", "ana@test.com");

        when(identity.currentUserId("token")).thenReturn(APPLICANT_ID);
        when(complexes.findById(complex.getId())).thenReturn(Optional.of(complex));
        when(units.findByIdAndComplex_Id(unit.getId(), complex.getId())).thenReturn(Optional.of(unit));
        when(memberships.findByUserIdAndComplex_Id(APPLICANT_ID, complex.getId())).thenReturn(Optional.empty());
        when(requests.existsByUserIdAndComplex_IdAndStatus(APPLICANT_ID, complex.getId(), JoinRequestStatus.PENDING))
                .thenReturn(false);
        when(requests.saveAndFlush(any(JoinRequest.class))).thenReturn(persisted);
        doThrow(new IllegalStateException("outbox caído"))
                .when(createdPublisher).publish(any(), any(), any(), any());

        JoinRequest created = service.create(
                new CreateJoinRequest(complex.getId(), unit.getId(), "XYZ123"),
                jwtWithClaims("Ana", "ana@test.com"));

        assertThat(created).isSameAs(persisted);
    }

    private JoinCode stubActiveCode(ResidentialComplex complex) {
        JoinCode code = new JoinCode(complex, "hash-abc", Instant.now());
        when(hasher.hash("XYZ123")).thenReturn("hash-abc");
        when(joinCodes.findByComplex_IdAndStatus(complex.getId(), JoinCodeStatus.ACTIVE))
                .thenReturn(Optional.of(code));
        return code;
    }

    private static ResidentialComplex complexWithOrg(String name, String auth0OrganizationId) {
        return new ResidentialComplex(UUID.randomUUID(), name, "Calle 1 # 2-3", "Popayán", 10, auth0OrganizationId);
    }

    private static IdentityClient.UserDetails userDetails() {
        return new IdentityClient.UserDetails(
                AUTH0_SUB, "test@example.com", "Juan", "Pérez", "300", true, null, null);
    }

    private static Jwt jwtWithClaims(String name, String email) {
        return Jwt.withTokenValue("token").header("alg", "none")
                .claim("https://urbanguard.com/name", name)
                .claim("email", email)
                .build();
    }
}
