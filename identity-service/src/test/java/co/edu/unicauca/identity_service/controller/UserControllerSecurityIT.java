package co.edu.unicauca.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Optional;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client.Auth0User;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.enums.Rol;
import co.edu.unicauca.identity_service.repository.UserRepository;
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
 * Integración controller + seguridad real (OAuth2 Resource Server, RBAC,
 * aislamiento por conjunto). Auth0 siempre mockeado (§34); el JWT se firma con
 * la clave de test y se valida por el JwtDecoder real del servicio.
 *
 * <p>{@code @Transactional} + H2: cada test es autónomo (rollback al terminar).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SecurityTestConfig.class)
@Transactional
class UserControllerSecurityIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository repository;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private Auth0Client auth0Client;

    private static final Long CONJUNTO = 10L;

    private String tokenAdmin() {
        return SecurityTestConfig.token("auth0|admin1", "ADMIN", CONJUNTO, null);
    }

    private String tokenResidente() {
        return SecurityTestConfig.token("auth0|res1", "RESIDENT", CONJUNTO, null);
    }

    private String tokenDeOtroConjunto() {
        return SecurityTestConfig.token("auth0|admin2", "ADMIN", 99L, null);
    }

    private void seedUsuario(String userId, String email, Rol rol, Long conjunto) {
        repository.saveAndFlush(Usuario.of(userId, email, rol, conjunto));
    }

    // ------------------------------------------------------------ seguridad

    @Test
    @DisplayName("sin token → 401")
    void sinTokenEs401() throws Exception {
        mvc.perform(get("/api/users"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("token con firma inválida → 401")
    void firmaInvalidaEs401() throws Exception {
        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + SecurityTestConfig.tokenFirmaInvalida()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("RESIDENT no puede administrar usuarios → 403")
    void residenteEs403() throws Exception {
        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenResidente()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADMIN de otro conjunto no accede a los datos de otro conjunto → 403")
    void adminDeOtroConjuntoEs403() throws Exception {
        seedUsuario("auth0|victima", "victima@example.com", Rol.RESIDENT, CONJUNTO);

        mvc.perform(get("/api/users/auth0|victima")
                        .header("Authorization", "Bearer " + tokenDeOtroConjunto()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("usuario no existente → 404")
    void inexistenteEs404() throws Exception {
        mvc.perform(get("/api/users/auth0|fantasma")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ operaciones

    @Test
    @DisplayName("GET de un usuario de mi conjunto → 200 con datos")
    void getUsuarioPropioConjunto200() throws Exception {
        seedUsuario("auth0|admin1", "admin@example.com", Rol.ADMIN, CONJUNTO);
        seedUsuario("auth0|r1", "r1@example.com", Rol.RESIDENT, CONJUNTO);

        mvc.perform(get("/api/users/auth0|r1")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("auth0|r1"))
                .andExpect(jsonPath("$.email").value("r1@example.com"))
                .andExpect(jsonPath("$.rol").value("RESIDENT"))
                .andExpect(jsonPath("$.conjuntoId").value(CONJUNTO))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(header().exists("X-Correlation-ID"));
    }

    @Test
    @DisplayName("provisión (POST) con ADMIN → 201; Auth0 mockeado, solo se persiste local")
    void provisionAdmin201() throws Exception {
        when(auth0Client.findUserByEmail("nuevo@example.com")).thenReturn(Optional.empty());
        when(auth0Client.createUser("nuevo@example.com", Rol.RESIDENT, CONJUNTO))
                .thenReturn(new Auth0User("auth0|nuevo", "nuevo@example.com",
                        Map.of("rol", "RESIDENT", "conjunto_id", "10")));

        String body = objectMapper.writeValueAsString(
                Map.of("email", "nuevo@example.com", "rol", "RESIDENT", "conjuntoId", CONJUNTO));

        mvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value("auth0|nuevo"))
                .andExpect(jsonPath("$.email").value("nuevo@example.com"));

        assertThat(repository.findByEmailIgnoreCase("nuevo@example.com")).isPresent();
        verify(auth0Client).createUser("nuevo@example.com", Rol.RESIDENT, CONJUNTO);
    }

    @Test
    @DisplayName("provisión con RESIDENT → 403")
    void provisionResidente403() throws Exception {
        String body = objectMapper.writeValueAsString(
                Map.of("email", "x@example.com", "rol", "RESIDENT", "conjuntoId", CONJUNTO));

        mvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenResidente())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("provisión vía M2M con scope write:users (Resident Service) → 201")
    void provisionM2MConScope201() throws Exception {
        when(auth0Client.findUserByEmail("m2m@example.com")).thenReturn(Optional.empty());
        when(auth0Client.createUser("m2m@example.com", Rol.GUARD, CONJUNTO))
                .thenReturn(new Auth0User("auth0|m2m", "m2m@example.com", Map.of()));

        String body = objectMapper.writeValueAsString(
                Map.of("email", "m2m@example.com", "rol", "GUARD", "conjuntoId", CONJUNTO));
        String m2mToken = SecurityTestConfig.token("auth0|client_credentials", null, null, "write:users read:users");

        mvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + m2mToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value("auth0|m2m"));
    }

    @Test
    @DisplayName("provisión con body inválido → 400 (validación)")
    void provisionBodyInvalido400() throws Exception {
        String body = objectMapper.writeValueAsString(
                Map.of("email", "no-es-un-email", "rol", "ROL_INEXISTENTE"));

        mvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists())
                .andExpect(jsonPath("$.path").value("/api/users"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    @DisplayName("PUT fija estado destino (idempotente) → 200")
    void putActualiza200() throws Exception {
        seedUsuario("auth0|r2", "r2@example.com", Rol.RESIDENT, CONJUNTO);

        String body = objectMapper.writeValueAsString(
                Map.of("rol", "GUARD", "conjuntoId", CONJUNTO));

        mvc.perform(put("/api/users/auth0|r2")
                        .header("Authorization", "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rol").value("GUARD"));
    }

    @Test
    @DisplayName("DELETE desactiva (soft delete) → 204 y luego GET responde 404")
    void deleteSoftDelete204() throws Exception {
        seedUsuario("auth0|r3", "r3@example.com", Rol.RESIDENT, CONJUNTO);

        mvc.perform(delete("/api/users/auth0|r3")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isNoContent());

        assertThat(repository.findByUserId("auth0|r3").orElseThrow().isActivo()).isFalse();

        mvc.perform(get("/api/users/auth0|r3")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isNotFound());
    }
}