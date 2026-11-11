package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreateGuardRequest;
import co.edu.unicauca.community_service.dto.response.CreateGuardResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class GuardOnboardingServiceTest {

    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID COMPLEX_ID = UUID.randomUUID();
    private static final UUID GUARD_PUBLIC_ID = UUID.randomUUID();
    private static final String JWT = "admin-jwt";
    private static final String AUTH0_SUB = "auth0|guard1";
    private static final String ORG_ID = "org_complex_1";
    private static final CreateGuardRequest REQUEST =
            new CreateGuardRequest("guard@example.com", "Carlos", "Pérez", "3001234567");

    @Mock
    private IdentityClient identityClient;
    @Mock
    private GuardCreationTransaction creation;
    @Mock
    private ResidentialComplexRepository complexes;
    @Mock
    private MembershipRepository memberships;

    private GuardOnboardingService service() {
        return new GuardOnboardingService(identityClient, creation, complexes, memberships);
    }

    private ResidentialComplex complexWithOrg() {
        return new ResidentialComplex(COMPLEX_ID, "Conjunto", "Calle 1", "Popayán", 10, ORG_ID);
    }

    private IdentityClient.StaffUser staff(boolean created) {
        return new IdentityClient.StaffUser(GUARD_PUBLIC_ID, AUTH0_SUB, REQUEST.email(),
                REQUEST.nombres(), REQUEST.apellidos(), REQUEST.telefono(), true, created);
    }

    @Test
    void exitoCreaStaffPromueveAgregaAOrgYPersisteMembresia() {
        ResidentialComplex complex = complexWithOrg();
        Membership membership = new Membership(GUARD_PUBLIC_ID, complex, MembershipRole.GUARD, null);
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complex));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);
        when(identityClient.createStaffUser(REQUEST.email(), REQUEST.nombres(), REQUEST.apellidos(),
                REQUEST.telefono())).thenReturn(staff(true));
        when(creation.create(GUARD_PUBLIC_ID, COMPLEX_ID)).thenReturn(membership);

        CreateGuardResponse response = service().create(COMPLEX_ID, REQUEST, JWT);

        assertThat(response.membershipId()).isEqualTo(membership.getId());
        assertThat(response.userId()).isEqualTo(GUARD_PUBLIC_ID);
        assertThat(response.email()).isEqualTo(REQUEST.email());
        assertThat(response.nombres()).isEqualTo(REQUEST.nombres());
        assertThat(response.role()).isEqualTo(MembershipRole.GUARD);
        verify(identityClient, never()).promoteRole(any(), any());
        verify(identityClient).addOrganizationMember(ORG_ID, AUTH0_SUB, "GUARD", true);
        verify(identityClient, never()).deactivateUser(any());
    }

    @Test
    void adminAjenoRecibe403() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complexWithOrg()));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(false);

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(identityClient, never()).createStaffUser(any(), any(), any(), any());
    }

    @Test
    void conjuntoInexistenteRecibe404() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void falloDeIdentitySePropagaComo502() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complexWithOrg()));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);
        when(identityClient.createStaffUser(any(), any(), any(), any()))
                .thenThrow(new ApiException(HttpStatus.BAD_GATEWAY, "Servicio de identidad no respondió correctamente"));

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        verify(creation, never()).create(any(), any());
    }

    @Test
    void siFallaMembresiaYUsuarioEsNuevoCompensaDesactivando() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complexWithOrg()));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);
        when(identityClient.createStaffUser(any(), any(), any(), any())).thenReturn(staff(true));
        doThrow(new ApiException(HttpStatus.CONFLICT, "El vigilante ya es personal de este conjunto"))
                .when(creation).create(GUARD_PUBLIC_ID, COMPLEX_ID);

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOf(ApiException.class);
        verify(identityClient).deactivateUser(GUARD_PUBLIC_ID);
    }

    @Test
    void siFallaMembresiaYUsuarioYaExistiaNoCompensa() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complexWithOrg()));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);
        when(identityClient.createStaffUser(any(), any(), any(), any())).thenReturn(staff(false));
        doThrow(new ApiException(HttpStatus.CONFLICT, "El vigilante ya es personal de este conjunto"))
                .when(creation).create(GUARD_PUBLIC_ID, COMPLEX_ID);

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOf(ApiException.class);
        verify(identityClient, never()).deactivateUser(eq(GUARD_PUBLIC_ID));
    }

    @Test
    void siFallaAgregarAOrgYUsuarioEsNuevoCompensaDesactivando() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complexWithOrg()));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);
        when(identityClient.createStaffUser(any(), any(), any(), any())).thenReturn(staff(true));
        doThrow(new ApiException(HttpStatus.BAD_GATEWAY, "Auth0 no asignó el rol"))
                .when(identityClient).addOrganizationMember(ORG_ID, AUTH0_SUB, "GUARD", true);

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        verify(identityClient).deactivateUser(GUARD_PUBLIC_ID);
        verify(creation, never()).create(any(), any());
    }

    @Test
    void siFallaAgregarAOrgYUsuarioYaExistiaNoCompensa() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complexWithOrg()));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);
        when(identityClient.createStaffUser(any(), any(), any(), any())).thenReturn(staff(false));
        doThrow(new ApiException(HttpStatus.BAD_GATEWAY, "Auth0 no asignó el rol"))
                .when(identityClient).addOrganizationMember(ORG_ID, AUTH0_SUB, "GUARD", true);

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOf(ApiException.class);
        verify(identityClient, never()).deactivateUser(eq(GUARD_PUBLIC_ID));
        verify(creation, never()).create(any(), any());
    }

    @Test
    void conjuntoConOrganizacionAuth0EnBlancoRecibe502() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(
                new ResidentialComplex(COMPLEX_ID, "Conjunto", "Calle 1", "Popayán", 10, "   ")));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        verify(identityClient, never()).createStaffUser(any(), any(), any(), any());
    }

    @Test
    void debeUsarLosDatosDelRequestCuandoIdentityNoDevuelveNombreNiCorreo() {
        Membership membership = new Membership(GUARD_PUBLIC_ID, complexWithOrg(), MembershipRole.GUARD, null);
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complexWithOrg()));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);
        when(identityClient.createStaffUser(any(), any(), any(), any())).thenReturn(
                new IdentityClient.StaffUser(GUARD_PUBLIC_ID, AUTH0_SUB, null, null,
                        REQUEST.apellidos(), REQUEST.telefono(), true, true));
        when(creation.create(GUARD_PUBLIC_ID, COMPLEX_ID)).thenReturn(membership);

        CreateGuardResponse response = service().create(COMPLEX_ID, REQUEST, JWT);

        assertThat(response.email()).isEqualTo(REQUEST.email());
        assertThat(response.nombres()).isEqualTo(REQUEST.nombres());
    }

    @Test
    void laCompensacionIgnoraElFalloAlDesactivarLaCuenta() {
        when(identityClient.currentUserId(JWT)).thenReturn(ADMIN_ID);
        when(complexes.findById(COMPLEX_ID)).thenReturn(Optional.of(complexWithOrg()));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(ADMIN_ID, COMPLEX_ID, MembershipRole.ADMIN))
                .thenReturn(true);
        when(identityClient.createStaffUser(any(), any(), any(), any())).thenReturn(staff(true));
        doThrow(new ApiException(HttpStatus.CONFLICT, "El vigilante ya es personal de este conjunto"))
                .when(creation).create(GUARD_PUBLIC_ID, COMPLEX_ID);
        doThrow(new ApiException(HttpStatus.BAD_GATEWAY, "Auth0 no permite desactivar"))
                .when(identityClient).deactivateUser(GUARD_PUBLIC_ID);

        assertThatThrownBy(() -> service().create(COMPLEX_ID, REQUEST, JWT))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("ya es personal");
        verify(identityClient).deactivateUser(GUARD_PUBLIC_ID);
    }
}
