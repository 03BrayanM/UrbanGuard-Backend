package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.dto.response.CreateComplexResponse;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.service.activation.ActivationCodeVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class ComplexOnboardingServiceTest {

    private static final UUID USER = UUID.randomUUID();
    private static final String JWT = "original-jwt";
    private static final CreateComplexRequest REQUEST =
            new CreateComplexRequest("0000", "Conjunto", "Calle 1", "Popayán", 100);

    @Mock
    private ActivationCodeVerifier verifier;
    @Mock
    private IdentityClient identityClient;
    @Mock
    private ComplexCreationTransaction creation;
    @Mock
    private ResidentialComplexRepository complexes;
    @Mock
    private MembershipRepository memberships;

    private ComplexOnboardingService service() {
        return new ComplexOnboardingService(verifier, identityClient, creation, complexes, memberships);
    }

    @Test
    void creaOrgAntesDePersistirYDevuelveLaRespuesta() {
        when(identityClient.currentUserId(JWT)).thenReturn(USER);
        when(complexes.findByNameAndAddressAndCity("Conjunto", "Calle 1", "Popayán")).thenReturn(Optional.empty());
        when(identityClient.createAuth0Organization(org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.eq("Conjunto"), org.mockito.ArgumentMatchers.eq(JWT)))
                .thenReturn("org_1");
        CreateComplexResponse expected = new CreateComplexResponse(UUID.randomUUID(), UUID.randomUUID(),
                MembershipRole.ADMIN);
        when(creation.create(org.mockito.ArgumentMatchers.eq(USER), org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.eq("org_1"), org.mockito.ArgumentMatchers.eq(REQUEST)))
                .thenReturn(expected);

        CreateComplexResponse response = service().create(REQUEST, JWT);

        assertThat(response).isEqualTo(expected);
        verify(identityClient).createAuth0Organization(
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.eq("Conjunto"), org.mockito.ArgumentMatchers.eq(JWT));
    }

    @Test
    void siLaPersistenciaFallaCompensaEliminandoLaOrgYRelanza() {
        when(identityClient.currentUserId(JWT)).thenReturn(USER);
        when(complexes.findByNameAndAddressAndCity("Conjunto", "Calle 1", "Popayán")).thenReturn(Optional.empty());
        when(identityClient.createAuth0Organization(
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.eq("Conjunto"), org.mockito.ArgumentMatchers.eq(JWT)))
                .thenReturn("org_1");
        doThrow(new RuntimeException("fallo DB")).when(creation).create(
                org.mockito.ArgumentMatchers.eq(USER),
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.eq("org_1"),
                org.mockito.ArgumentMatchers.eq(REQUEST));

        assertThatThrownBy(() -> service().create(REQUEST, JWT)).isInstanceOf(RuntimeException.class);
        verify(identityClient).deleteAuth0Organization("org_1", JWT);
    }

    @Test
    void reintentoDelMismoCreadorDevuelveLoExistenteSinCrearOrg() {
        ResidentialComplex complex = new ResidentialComplex("Conjunto", "Calle 1", "Popayán", 100);
        Membership membership = new Membership(USER, complex, MembershipRole.ADMIN, null);
        when(identityClient.currentUserId(JWT)).thenReturn(USER);
        when(complexes.findByNameAndAddressAndCity("Conjunto", "Calle 1", "Popayán"))
                .thenReturn(Optional.of(complex));
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(USER, complex.getId())).thenReturn(Optional.of(membership));

        CreateComplexResponse response = service().create(REQUEST, JWT);

        assertThat(response.complexId()).isEqualTo(complex.getId());
        assertThat(response.membershipId()).isEqualTo(membership.getId());
        assertThat(response.role()).isEqualTo(MembershipRole.ADMIN);
        verify(identityClient, never()).createAuth0Organization(
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.<String>any(), org.mockito.ArgumentMatchers.<String>any());
        verify(creation, never()).create(
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.<String>any(),
                org.mockito.ArgumentMatchers.<CreateComplexRequest>any());
    }

    @Test
    void duplicadoDeOtroUsuarioEsConflictoSinTocarAuth0() {
        ResidentialComplex complex = new ResidentialComplex("Conjunto", "Calle 1", "Popayán", 100);
        when(identityClient.currentUserId(JWT)).thenReturn(USER);
        when(complexes.findByNameAndAddressAndCity("Conjunto", "Calle 1", "Popayán"))
                .thenReturn(Optional.of(complex));
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(USER, complex.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().create(REQUEST, JWT))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(identityClient, never()).createAuth0Organization(
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.<String>any(), org.mockito.ArgumentMatchers.<String>any());
    }

    @Test
    void siLaCompensacionFallaSeRelanzaElErrorOriginal() {
        when(identityClient.currentUserId(JWT)).thenReturn(USER);
        when(complexes.findByNameAndAddressAndCity("Conjunto", "Calle 1", "Popayán")).thenReturn(Optional.empty());
        when(identityClient.createAuth0Organization(
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.eq("Conjunto"), org.mockito.ArgumentMatchers.eq(JWT)))
                .thenReturn("org_1");
        doThrow(new RuntimeException("fallo DB")).when(creation).create(
                org.mockito.ArgumentMatchers.eq(USER),
                org.mockito.ArgumentMatchers.<UUID>any(),
                org.mockito.ArgumentMatchers.eq("org_1"),
                org.mockito.ArgumentMatchers.eq(REQUEST));
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "identidad caída"))
                .when(identityClient).deleteAuth0Organization("org_1", JWT);

        assertThatThrownBy(() -> service().create(REQUEST, JWT))
                .isInstanceOfSatisfying(RuntimeException.class,
                        error -> assertThat(error.getMessage()).isEqualTo("fallo DB"));
    }
}