package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Optional;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.config.Auth0Properties;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.InvalidAuthenticatedSubjectException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
class Auth0OrganizationServiceTest {

    @Mock
    private Auth0Client auth0Client;

    private Auth0OrganizationService service;

    @BeforeEach
    void setUp() {
        Auth0Properties props = new Auth0Properties(
                "test.domain", "client", "secret", "aud", "conn", Duration.ofSeconds(3), "rol_admin", "rol_resident", "rol_guard", null, null, Duration.ofSeconds(300), "reset-client");
        service = new Auth0OrganizationService(auth0Client, props);
    }

    @Test
    void creaOrgAgregaMiembroYAsignaRolAdmin() {
        when(auth0Client.createOrganization("c_org", "Mi Conjunto")).thenReturn("org_1");

        String orgId = service.createForUser("auth0|usuario", "c_org", "Mi Conjunto");

        assertThat(orgId).isEqualTo("org_1");
        verify(auth0Client).addOrganizationMember("org_1", "auth0|usuario");
        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_admin");
    }

    @Test
    void siFallaAsignarRolCompensaEliminandoLaOrg() {
        when(auth0Client.createOrganization("c_org", "Mi Conjunto")).thenReturn("org_1");
        doThrow(new Auth0Exception(HttpStatus.BAD_GATEWAY, "role fail")).when(auth0Client)
                .assignOrganizationRole("org_1", "auth0|usuario", "rol_admin");

        assertThatThrownBy(() -> service.createForUser("auth0|usuario", "c_org", "Mi Conjunto"))
                .isInstanceOf(Auth0Exception.class);
        verify(auth0Client).deleteOrganization("org_1");
    }

    @Test
    void siElSlugYaExisteReutilizaLaOrgExistente() {
        when(auth0Client.createOrganization("c_org", "Mi Conjunto"))
                .thenThrow(new Auth0Exception(HttpStatus.CONFLICT, "org duplicate"));
        when(auth0Client.findOrganizationIdByName("c_org")).thenReturn(Optional.of("org_2"));

        String orgId = service.createForUser("auth0|usuario", "c_org", "Mi Conjunto");

        assertThat(orgId).isEqualTo("org_2");
        verify(auth0Client).addOrganizationMember("org_2", "auth0|usuario");
        verify(auth0Client).assignOrganizationRole("org_2", "auth0|usuario", "rol_admin");
    }

    @Test
    void sinSubjectLanza401() {
        assertThatThrownBy(() -> service.createForUser("", "c_org", "Mi Conjunto"))
                .isInstanceOf(InvalidAuthenticatedSubjectException.class);
        verify(auth0Client, never()).createOrganization("c_org", "Mi Conjunto");
    }

    @Test
    void eliminaSoloSiElPortadorEsMiembro() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.delete("org_1", "auth0|usuario");

        verify(auth0Client).deleteOrganization("org_1");
    }

    @Test
    void noEliminaSiElPortadorNoEsMiembro() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|intruso")).thenReturn(false);

        assertThatThrownBy(() -> service.delete("org_1", "auth0|intruso"))
                .isInstanceOf(AccessDeniedException.class);
        verify(auth0Client, never()).deleteOrganization("org_1");
    }
}