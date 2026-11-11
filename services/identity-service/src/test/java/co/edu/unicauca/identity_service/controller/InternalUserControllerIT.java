package co.edu.unicauca.identity_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.service.UserService;
import co.edu.unicauca.identity_service.support.SecurityTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SecurityTestConfig.class)
class InternalUserControllerIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private UserService userService;

    @Test
    void requiereSecretoInternoYNoJwt() throws Exception {
        mvc.perform(put("/api/users/auth0|u1/rol")
                        .header("X-Internal-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("rol", "RESIDENT"))))
                .andExpect(status().isNoContent());

        verify(userService).promoteRole("auth0|u1", "RESIDENT");
    }

    @Test
    void creaStaffConSecretoInterno() throws Exception {
        when(userService.createStaffUser(any())).thenReturn(new UserResponse(
                UUID.randomUUID(), "auth0|g1", "g@example.com", "Carlos", "Pérez", "3001234567",
                true, Instant.now(), Instant.now(), true));

        mvc.perform(post("/api/users/staff")
                        .header("X-Internal-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "g@example.com",
                                "nombres", "Carlos",
                                "apellidos", "Pérez",
                                "telefono", "3001234567"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.publicId").exists())
                .andExpect(jsonPath("$.created").value(true));

        verify(userService).createStaffUser(any());
    }

    @Test
    void staffSinSecretoEs403() throws Exception {
        mvc.perform(post("/api/users/staff")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "g@example.com",
                                "nombres", "Carlos",
                                "apellidos", "Pérez",
                                "telefono", "3001234567"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void rechazaUserAunqueSeaEstadoDeUi() throws Exception {
        mvc.perform(put("/api/users/auth0|u1/rol")
                        .header("X-Internal-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("rol", "USER"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void userIdConFormatoInvalidoEs400() throws Exception {
        mvc.perform(put("/api/users/sin-pipe/rol")
                        .header("X-Internal-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("rol", "ADMIN"))))
                .andExpect(status().isBadRequest());

        verify(userService, never()).promoteRole(any(), any());
    }

    @Test
    void sinSecretoEs403() throws Exception {
        mvc.perform(put("/api/users/auth0|u1/rol")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("rol", "RESIDENT"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void desactivaPorUuidInternoConSecretoCompartido() throws Exception {
        UUID publicId = UUID.randomUUID();

        mvc.perform(delete("/api/users/internal/{publicId}", publicId)
                        .header("X-Internal-Key", "test-internal-key"))
                .andExpect(status().isNoContent());

        verify(userService).deactivateByPublicId(publicId);
    }

    @Test
    void desactivacionInternaSinSecretoEs403() throws Exception {
        UUID publicId = UUID.randomUUID();

        mvc.perform(delete("/api/users/internal/{publicId}", publicId))
                .andExpect(status().isForbidden());

        verify(userService, never()).deactivateByPublicId(any());
    }
}
