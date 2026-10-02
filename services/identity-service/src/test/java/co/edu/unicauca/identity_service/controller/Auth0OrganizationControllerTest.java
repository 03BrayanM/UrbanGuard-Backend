package co.edu.unicauca.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.edu.unicauca.identity_service.config.InternalAuthProperties;
import co.edu.unicauca.identity_service.dto.CreateOrganizationRequest;
import co.edu.unicauca.identity_service.dto.CreateOrganizationResponse;
import co.edu.unicauca.identity_service.service.Auth0OrganizationService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Guard de {@code X-Internal-Key} del controller S2S de organizaciones. Casos que el
 * slice de contexto no alcanza: secreto configurado en blanco y secreto distinto
 * al enviado.
 */
class Auth0OrganizationControllerTest {

    private static final CreateOrganizationRequest REQUEST = new CreateOrganizationRequest("c_org", "Conjunto");

    @Test
    void shouldCreateOrganizationWithValidInternalKey() {
        Auth0OrganizationService service = mock(Auth0OrganizationService.class);
        when(service.createForUser("auth0|usuario", "c_org", "Conjunto")).thenReturn("org_1");
        Auth0OrganizationController controller = new Auth0OrganizationController(
                service, new InternalAuthProperties("secret"));
        Jwt jwt = mock(Jwt.class);
        when(jwt.getSubject()).thenReturn("auth0|usuario");

        CreateOrganizationResponse response = controller.create(REQUEST, jwt, "secret");

        assertThat(response.auth0OrganizationId()).isEqualTo("org_1");
    }

    @Test
    void shouldRejectMissingConfiguredSecret() {
        Auth0OrganizationService service = mock(Auth0OrganizationService.class);
        Auth0OrganizationController controller = new Auth0OrganizationController(
                service, new InternalAuthProperties(null));

        assertThatThrownBy(() -> controller.create(REQUEST, null, null))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(service);
    }

    @Test
    void shouldRejectBlankConfiguredSecret() {
        Auth0OrganizationService service = mock(Auth0OrganizationService.class);
        Auth0OrganizationController controller = new Auth0OrganizationController(
                service, new InternalAuthProperties("   "));

        assertThatThrownBy(() -> controller.create(REQUEST, null, "anything"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(service);
    }

    @Test
    void shouldRejectMismatchedInternalKey() {
        Auth0OrganizationService service = mock(Auth0OrganizationService.class);
        Auth0OrganizationController controller = new Auth0OrganizationController(
                service, new InternalAuthProperties("secret"));

        assertThatThrownBy(() -> controller.create(REQUEST, null, "otro-secreto"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(service);
    }
}
