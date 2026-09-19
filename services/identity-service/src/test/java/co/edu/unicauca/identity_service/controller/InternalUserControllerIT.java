package co.edu.unicauca.identity_service.controller;

import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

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
    void rechazaUserAunqueSeaEstadoDeUi() throws Exception {
        mvc.perform(put("/api/users/auth0|u1/rol")
                        .header("X-Internal-Key", "test-internal-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("rol", "USER"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sinSecretoEs403() throws Exception {
        mvc.perform(put("/api/users/auth0|u1/rol")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("rol", "RESIDENT"))))
                .andExpect(status().isForbidden());
    }
}
