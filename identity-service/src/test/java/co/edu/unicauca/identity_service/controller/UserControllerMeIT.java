package co.edu.unicauca.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.entity.Usuario;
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SecurityTestConfig.class)
@Transactional
class UserControllerMeIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository repository;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private Auth0Client auth0Client;

    private static final String SUB_USUARIO = "auth0|me1";
    private static final String EMAIL_USUARIO = "me@example.com";
    private static final String NOMBRES = "Ana Lucia";
    private static final String APELLIDOS = "Gomez Perez";
    private static final String TELEFONO = "+57 300 1234567";

    private String tokenUsuario(String sub, String email) {
        return SecurityTestConfig.token(sub, email, "USUARIO", null);
    }

    private void seedUsuario(String userId, String email) {
        repository.saveAndFlush(Usuario.of(userId, email, NOMBRES, APELLIDOS, TELEFONO));
    }

    @Test
    @DisplayName("GET /me: usuario nuevo -> crea y devuelve perfil con campos en null")
    void getMe_usuarioNuevo_creaYDevuelvePerfil() throws Exception {
        mvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + tokenUsuario(SUB_USUARIO, EMAIL_USUARIO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(SUB_USUARIO))
                .andExpect(jsonPath("$.email").value(EMAIL_USUARIO))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.nombres").doesNotExist())
                .andExpect(jsonPath("$.apellidos").doesNotExist())
                .andExpect(jsonPath("$.telefono").doesNotExist());

        Usuario created = repository.findByUserId(SUB_USUARIO).orElseThrow();
        assertThat(created.getNombres()).isNull();
        assertThat(created.getApellidos()).isNull();
        assertThat(created.getTelefono()).isNull();
        assertThat(created.isActivo()).isTrue();
    }

    @Test
    @DisplayName("GET /me: usuario existente -> devuelve el perfil sin duplicar fila")
    void getMe_usuarioExistente_devuelvePerfilSinDuplicar() throws Exception {
        seedUsuario(SUB_USUARIO, EMAIL_USUARIO);
        long countBefore = repository.count();

        mvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + tokenUsuario(SUB_USUARIO, EMAIL_USUARIO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(SUB_USUARIO))
                .andExpect(jsonPath("$.nombres").value(NOMBRES))
                .andExpect(jsonPath("$.apellidos").value(APELLIDOS))
                .andExpect(jsonPath("$.telefono").value(TELEFONO));

        assertThat(repository.count()).isEqualTo(countBefore);
    }

    @Test
    @DisplayName("GET /me: dos llamadas del mismo usuario nuevo -> no crea dos filas ni falla con 500")
    void getMe_dosLlamadasConcurrentes_noDuplicaFila() throws Exception {
        String sub = "auth0|concurrent";
        String jwt = SecurityTestConfig.token(sub, "concurrent@example.com", "USUARIO", null);

        mvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(sub))
                .andExpect(jsonPath("$.nombres").doesNotExist());

        mvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(sub))
                .andExpect(jsonPath("$.nombres").doesNotExist());

        assertThat(repository.findByUserId(sub)).isPresent();
    }

    @Test
    @DisplayName("GET /me: sin token -> 401")
    void getMe_sinToken_devuelve401() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /me: token con firma invalida -> 401")
    void getMe_tokenFirmaInvalida_devuelve401() throws Exception {
        mvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + SecurityTestConfig.tokenFirmaInvalida()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PUT /me: actualiza nombres/apellidos/telefono correctamente")
    void putMe_actualizaCamposCorrectamente() throws Exception {
        seedUsuario(SUB_USUARIO, EMAIL_USUARIO);
        String body = objectMapper.writeValueAsString(
                Map.of("nombres", "Carlos", "apellidos", "Ruiz", "telefono", "+57 310 9999999"));

        mvc.perform(put("/api/users/me")
                        .header("Authorization", "Bearer " + tokenUsuario(SUB_USUARIO, EMAIL_USUARIO))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(SUB_USUARIO))
                .andExpect(jsonPath("$.nombres").value("Carlos"))
                .andExpect(jsonPath("$.apellidos").value("Ruiz"))
                .andExpect(jsonPath("$.telefono").value("+57 310 9999999"));

        Usuario updated = repository.findByUserId(SUB_USUARIO).orElseThrow();
        assertThat(updated.getNombres()).isEqualTo("Carlos");
        assertThat(updated.getApellidos()).isEqualTo("Ruiz");
        assertThat(updated.getTelefono()).isEqualTo("+57 310 9999999");
    }

    @Test
    @DisplayName("PUT /me: actualizacion parcial no borra los campos no enviados")
    void putMe_actualizacionParcial_noBorraCamposNoEnviados() throws Exception {
        seedUsuario(SUB_USUARIO, EMAIL_USUARIO);

        String body = objectMapper.writeValueAsString(Map.of("telefono", "+57 320 0000000"));

        mvc.perform(put("/api/users/me")
                        .header("Authorization", "Bearer " + tokenUsuario(SUB_USUARIO, EMAIL_USUARIO))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombres").value(NOMBRES))
                .andExpect(jsonPath("$.apellidos").value(APELLIDOS))
                .andExpect(jsonPath("$.telefono").value("+57 320 0000000"));

        Usuario updated = repository.findByUserId(SUB_USUARIO).orElseThrow();
        assertThat(updated.getNombres()).isEqualTo(NOMBRES);
        assertThat(updated.getApellidos()).isEqualTo(APELLIDOS);
        assertThat(updated.getTelefono()).isEqualTo("+57 320 0000000");
    }

    @Test
    @DisplayName("PUT /me: intento de enviar email/userId/activo en el body -> se ignoran")
    void putMe_intentaEnviarEmailUserIdActivo_seIgnora() throws Exception {
        seedUsuario(SUB_USUARIO, EMAIL_USUARIO);

        String body = objectMapper.writeValueAsString(Map.of(
                "email", "otro@example.com",
                "userId", "auth0|otro",
                "activo", false,
                "nombres", "Hacker"));

        mvc.perform(put("/api/users/me")
                        .header("Authorization", "Bearer " + tokenUsuario(SUB_USUARIO, EMAIL_USUARIO))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(SUB_USUARIO))
                .andExpect(jsonPath("$.email").value(EMAIL_USUARIO))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.nombres").value("Hacker"));

        Usuario updated = repository.findByUserId(SUB_USUARIO).orElseThrow();
        assertThat(updated.getEmail()).isEqualTo(EMAIL_USUARIO);
        assertThat(updated.getUserId()).isEqualTo(SUB_USUARIO);
        assertThat(updated.isActivo()).isTrue();
    }

    @Test
    @DisplayName("PUT /me: el userId siempre sale del JWT - no se puede actualizar otro perfil")
    void putMe_noPuedeActualizarOtroUsuario() throws Exception {
        seedUsuario("auth0|alice", "alice@example.com");
        seedUsuario("auth0|bob", "bob@example.com");

        String body = objectMapper.writeValueAsString(Map.of("nombres", "Alice Actualizada"));

        mvc.perform(put("/api/users/me")
                        .header("Authorization", "Bearer " + SecurityTestConfig.token("auth0|alice", "alice@example.com", "USUARIO", null))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("auth0|alice"))
                .andExpect(jsonPath("$.nombres").value("Alice Actualizada"));

        Usuario bob = repository.findByUserId("auth0|bob").orElseThrow();
        assertThat(bob.getNombres()).isEqualTo(NOMBRES);
    }
}
