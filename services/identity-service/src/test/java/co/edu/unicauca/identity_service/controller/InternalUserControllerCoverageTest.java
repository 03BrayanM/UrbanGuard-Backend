package co.edu.unicauca.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.identity_service.config.InternalAuthProperties;
import co.edu.unicauca.identity_service.dto.RolePromotionRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.exception.BadRequestException;
import co.edu.unicauca.identity_service.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class InternalUserControllerCoverageTest {

    @Test
    void getByPublicIdUsaElServicioConSecretoValido() {
        UserService userService = mock(UserService.class);
        InternalUserController controller = new InternalUserController(
                userService, new InternalAuthProperties("secret"));
        UUID id = UUID.randomUUID();
        UserResponse response = new UserResponse(
                UUID.randomUUID(), "auth0|user", "user@example.com", "Nombre", "Apellido", "123", true,
                Instant.now(), Instant.now(), null);
        when(userService.getByPublicId(id)).thenReturn(response);

        assertThat(controller.getByPublicId(id, "secret")).isSameAs(response);
    }

    @Test
    void rechazaSecretoNuloOEnBlanco() {
        UserService userService = mock(UserService.class);
        InternalUserController controller = new InternalUserController(
                userService, new InternalAuthProperties(null));
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> controller.getByPublicId(id, "anything"))
                .isInstanceOf(AccessDeniedException.class);

        InternalUserController blankController = new InternalUserController(
                userService, new InternalAuthProperties("  "));
        assertThatThrownBy(() -> blankController.getByPublicId(id, "anything"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(userService);
    }

    @Test
    void rechazaSecretoDistintoAlConfigurado() {
        UserService userService = mock(UserService.class);
        InternalUserController controller = new InternalUserController(
                userService, new InternalAuthProperties("secret"));

        assertThatThrownBy(() -> controller.getByPublicId(UUID.randomUUID(), "otro"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(userService);
    }

    @Test
    void promoteRoleValidaElFormatoDelUserIdAntesDeLlamarAlServicio() {
        UserService userService = mock(UserService.class);
        InternalUserController controller = new InternalUserController(
                userService, new InternalAuthProperties("secret"));

        assertThatThrownBy(() -> controller.promoteRole("sin-pipe", new RolePromotionRequest("ADMIN"), "secret"))
                .isInstanceOf(BadRequestException.class);

        verifyNoInteractions(userService);
    }

    @Test
    void promoteRoleConUserIdValidoDelegaEnElServicio() {
        UserService userService = mock(UserService.class);
        InternalUserController controller = new InternalUserController(
                userService, new InternalAuthProperties("secret"));

        controller.promoteRole("auth0|u1", new RolePromotionRequest("GUARD"), "secret");

        verify(userService).promoteRole("auth0|u1", "GUARD");
    }
}
