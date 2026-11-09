package co.edu.unicauca.identity_service.controller;

import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.Map;

import co.edu.unicauca.identity_service.service.Auth0OrganizationService;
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
class Auth0OrganizationControllerCoverageIT {

    private static final String INTERNAL_KEY = "test-internal-key";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private Auth0OrganizationService service;

    @Test
    void agregaMiembroDesdeElCuerpoConHeaderInterno() throws Exception {
        String token = SecurityTestConfig.token("auth0|usuario", "ADMIN", null);
        String body = objectMapper.writeValueAsString(Map.of("userId", "auth0|miembro"));

        mvc.perform(post("/api/auth0/organizations/org_1/members")
                        .header("Authorization", "Bearer " + token)
                        .header("X-Internal-Key", INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNoContent());

        verify(service).addMember("org_1", "auth0|miembro", null, false);
    }

    @Test
    void rechazaInclusionSinHeaderInterno() throws Exception {
        String token = SecurityTestConfig.token("auth0|usuario", "ADMIN", null);
        String body = objectMapper.writeValueAsString(Map.of("userId", "auth0|miembro"));

        mvc.perform(post("/api/auth0/organizations/org_1/members")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void agregaMiembroExigiendoElRolCuandoSeSolicita() throws Exception {
        String token = SecurityTestConfig.token("auth0|usuario", "ADMIN", null);
        String body = objectMapper.writeValueAsString(
                Map.of("userId", "auth0|miembro", "rol", "RESIDENT", "requireRole", true));

        mvc.perform(post("/api/auth0/organizations/org_1/members")
                        .header("Authorization", "Bearer " + token)
                        .header("X-Internal-Key", INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNoContent());

        verify(service).addMember("org_1", "auth0|miembro", "RESIDENT", true);
    }

    @Test
    void eliminaMiembroConHeaderInterno() throws Exception {
        String token = SecurityTestConfig.token("auth0|usuario", "ADMIN", null);

        mvc.perform(delete(URI.create("/api/auth0/organizations/org_1/members/auth0%7Cmiembro"))
                        .header("Authorization", "Bearer " + token)
                        .header("X-Internal-Key", INTERNAL_KEY))
                .andExpect(status().isNoContent());

        verify(service).removeMember("org_1", "auth0|miembro");
    }

    @Test
    void rechazaEliminarMiembroSinHeaderInterno() throws Exception {
        String token = SecurityTestConfig.token("auth0|usuario", "ADMIN", null);

        mvc.perform(delete(URI.create("/api/auth0/organizations/org_1/members/auth0%7Cmiembro"))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
