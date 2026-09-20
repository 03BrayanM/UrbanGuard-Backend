package co.edu.unicauca.identity_service.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import co.edu.unicauca.identity_service.service.Auth0OrganizationService;
import co.edu.unicauca.identity_service.support.SecurityTestConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Integración del controller S2S de Auth0 Organizations: JWT requerido, header
 * interno requerido, miembro/borrador desde el {@code sub} del portador. El
 * {@link Auth0OrganizationService} se mockea; la seguridad real (Resource Server)
 * se ejercita igual que en {@link UserControllerSecurityIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SecurityTestConfig.class)
@Transactional
class Auth0OrganizationControllerIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private Auth0OrganizationService service;

    private static final String INTERNAL_KEY = "test-internal-key";

    private String token() {
        return SecurityTestConfig.token("auth0|usuario", "ADMIN", null);
    }

    private String body(String name, String displayName) throws Exception {
        return objectMapper.writeValueAsString(Map.of("name", name, "displayName", displayName));
    }

    @Test
    @DisplayName("POST sin JWT → 401")
    void postSinJwtEs401() throws Exception {
        mvc.perform(post("/api/auth0/organizations")
                        .header("X-Internal-Key", INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("c_abc", "Conjunto")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST sin header interno → 403")
    void postSinInternalKeyEs403() throws Exception {
        mvc.perform(post("/api/auth0/organizations")
                        .header("Authorization", "Bearer " + token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("c_abc", "Conjunto")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST con header interno inválido → 403")
    void postInternalKeyInvalidaEs403() throws Exception {
        mvc.perform(post("/api/auth0/organizations")
                        .header("Authorization", "Bearer " + token())
                        .header("X-Internal-Key", "otra")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("c_abc", "Conjunto")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST válido → 201 con auth0OrganizationId")
    void postValidoEs201() throws Exception {
        when(service.createForUser("auth0|usuario", "c_abc", "Conjunto")).thenReturn("org_1");

        mvc.perform(post("/api/auth0/organizations")
                        .header("Authorization", "Bearer " + token())
                        .header("X-Internal-Key", INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("c_abc", "Conjunto")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.auth0OrganizationId").value("org_1"));

        verify(service).createForUser("auth0|usuario", "c_abc", "Conjunto");
    }

    @Test
    @DisplayName("POST con slug inválido → 400")
    void postSlugInvalidoEs400() throws Exception {
        mvc.perform(post("/api/auth0/organizations")
                        .header("Authorization", "Bearer " + token())
                        .header("X-Internal-Key", INTERNAL_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("NO ES UN SLUG", "Conjunto")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("DELETE con JWT y header interno → 204")
    void deleteValidoEs204() throws Exception {
        mvc.perform(delete("/api/auth0/organizations/org_1")
                        .header("Authorization", "Bearer " + token())
                        .header("X-Internal-Key", INTERNAL_KEY))
                .andExpect(status().isNoContent());

        verify(service).delete("org_1", "auth0|usuario");
    }

    @Test
    @DisplayName("DELETE sin header interno → 403")
    void deleteSinInternalKeyEs403() throws Exception {
        mvc.perform(delete("/api/auth0/organizations/org_1")
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isForbidden());
    }
}