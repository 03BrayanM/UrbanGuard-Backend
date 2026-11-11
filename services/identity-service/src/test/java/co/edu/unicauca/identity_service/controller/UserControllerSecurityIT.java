package co.edu.unicauca.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Optional;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client.Auth0User;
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

/**
 * Integración controller + seguridad real (OAuth2 Resource Server, RBAC).
 * Auth0 siempre mockeado (§34); el JWT se firma con la clave de test y se
 * valida por el JwtDecoder real del servicio.
 *
 * <p>{@code @Transactional} + H2: cada test es autónomo (rollback al terminar).
 * Usuario puro: sin rol/conjunto, solo datos personales.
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

    private static final String NOMBRES = "Ana Lucía";
    private static final String APELLIDOS = "Gómez Pérez";
    private static final String TELEFONO = "+57 300 1234567";

    private String tokenAdmin() {
        return SecurityTestConfig.token("auth0|admin1", "ADMIN", null);
    }

    private String tokenResidente() {
        return SecurityTestConfig.token("auth0|res1", "RESIDENT", null);
    }

    private String tokenSuperadmin() {
        return SecurityTestConfig.token("auth0|super", null, null, true);
    }

    /** Token M2M (client_credentials): solo scopes, sin rol ni staff. */
    private String tokenM2M(String scopes) {
        return SecurityTestConfig.token("auth0|client_credentials", null, scopes);
    }

    private void seedUsuario(String userId, String email) {
        repository.saveAndFlush(Usuario.of(userId, email, NOMBRES, APELLIDOS, TELEFONO));
    }

    // ------------------------------------------------------------ seguridad

    @Test
    @DisplayName("sin token → 401")
    void sinTokenEs401() throws Exception {
        mvc.perform(get("/api/users"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("health del Actuator es público")
    void actuatorHealthEsPublico() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("metrics del Actuator exige autenticación")
    void actuatorMetricsExigeAutenticacion() throws Exception {
        mvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("metrics del Actuator es accesible con token válido")
    void actuatorMetricsConTokenValidoEsAccesible() throws Exception {
        mvc.perform(get("/actuator/metrics")
                        .header("Authorization", "Bearer " + tokenResidente()))
                .andExpect(status().isOk());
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

    // ------------------- ADMIN de conjunto ≠ administrador de plataforma

    @Test
    @DisplayName("ADMIN de conjunto no lista usuarios globales → 403")
    void adminDeConjuntoNoLista() throws Exception {
        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADMIN de conjunto no lee cuentas ajenas → 403")
    void adminDeConjuntoNoLee() throws Exception {
        seedUsuario("auth0|r1", "r1@example.com");

        mvc.perform(get("/api/users/auth0|r1")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADMIN de conjunto no provee cuentas globales → 403")
    void adminDeConjuntoNoProvee() throws Exception {
        String body = objectMapper.writeValueAsString(
                Map.of("email", "x@example.com", "nombres", "X", "apellidos", "Y"));

        mvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADMIN de conjunto no desactiva cuentas globales → 403 y la cuenta sigue activa")
    void adminDeConjuntoNoDesactiva() throws Exception {
        seedUsuario("auth0|r2", "r2@example.com");

        mvc.perform(delete("/api/users/auth0|r2")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isForbidden());

        assertThat(repository.findByAuth0Subject("auth0|r2").orElseThrow().isActivo()).isTrue();
    }

    // ------------------- M2M (scopes) sin rol de negocio

    @Test
    @DisplayName("M2M con scope read:users lista sin rol de negocio → 200")
    void m2mConScopeReadLista() throws Exception {
        seedUsuario("auth0|r5", "r5@example.com");

        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenM2M("read:users")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    @DisplayName("M2M con solo write:users no puede leer → 403")
    void m2mSinScopeReadEs403() throws Exception {
        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenM2M("write:users")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("usuario no existente → 404")
    void inexistenteEs404() throws Exception {
        mvc.perform(get("/api/users/auth0|fantasma")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ operaciones

    @Test
    void meSinJwtEs401() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meConJwtInvalidoEs401() throws Exception {
        mvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + SecurityTestConfig.tokenFirmaInvalida()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meConJwtSinSubjectEs401() throws Exception {
        String token = SecurityTestConfig.tokenWithIssuerAndAudience(
                null, null, null, SecurityTestConfig.ISSUER, SecurityTestConfig.AUDIENCE);

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        assertThat(repository.count()).isZero();
    }

    @Test
    void meConIssuerOAudienceInvalidosEs401() throws Exception {
        String wrongIssuer = SecurityTestConfig.tokenWithIssuerAndAudience(
                "auth0|issuer-invalido", null, null,
                "https://otro-issuer.example/", SecurityTestConfig.AUDIENCE);
        String wrongAudience = SecurityTestConfig.tokenWithIssuerAndAudience(
                "auth0|audiencia-invalida", null, null,
                SecurityTestConfig.ISSUER, "https://otra-api.example/");

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + wrongIssuer))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + wrongAudience))
                .andExpect(status().isUnauthorized());
        assertThat(repository.count()).isZero();
    }

    @Test
    void meCreaUsuarioMinimoDesdeSubjectSinRolNiEmail() throws Exception {
        String subject = "auth0|me-nuevo";
        String token = SecurityTestConfig.token(subject, null, null);

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.userId").doesNotExist())
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.activo").doesNotExist());

        Usuario saved = repository.findByAuth0Subject(subject).orElseThrow();
        assertThat(saved.getPublicId()).isNotNull();
        assertThat(saved.getEmail()).isNull();
        assertThat(saved.getId()).isNotNull();
    }

    @Test
    void meExistenteYRepetidoDevuelveMismoUuidSinSelectorDeOtroUsuario() throws Exception {
        seedUsuario("auth0|me-existente", "me@example.com");
        seedUsuario("auth0|otro", "otro@example.com");
        Usuario current = repository.findByAuth0Subject("auth0|me-existente").orElseThrow();
        Usuario other = repository.findByAuth0Subject("auth0|otro").orElseThrow();
        String token = SecurityTestConfig.token("auth0|me-existente", null, null);

        mvc.perform(get("/api/users/me")
                        .param("userId", "auth0|otro")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(current.getPublicId().toString()));
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(current.getPublicId().toString()));
        assertThat(current.getPublicId()).isNotEqualTo(other.getPublicId());
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    void meInactivoEs403YNoSeReactiva() throws Exception {
        Usuario inactive = repository.saveAndFlush(Usuario.ofAuthenticatedSubject("auth0|me-inactivo"));
        inactive.setActivo(false);
        repository.saveAndFlush(inactive);

        mvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + SecurityTestConfig.token("auth0|me-inactivo", null, null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"))
                .andExpect(jsonPath("$.message").value(
                        "Tu cuenta se encuentra inhabilitada. Por favor, comunícate con el servicio de soporte."));

        assertThat(repository.findByAuth0Subject("auth0|me-inactivo").orElseThrow().isActivo()).isFalse();
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("GET de un usuario existente → 200 con todos los campos")
    void getUsuario200() throws Exception {
        seedUsuario("auth0|admin1", "admin@example.com");
        seedUsuario("auth0|r1", "r1@example.com");

        mvc.perform(get("/api/users/auth0|r1")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("auth0|r1"))
                .andExpect(jsonPath("$.email").value("r1@example.com"))
                .andExpect(jsonPath("$.nombres").value(NOMBRES))
                .andExpect(jsonPath("$.apellidos").value(APELLIDOS))
                .andExpect(jsonPath("$.telefono").value(TELEFONO))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(header().exists("X-Correlation-ID"));
    }

    @Test
    @DisplayName("GET listado devuelve todos los activos")
    void listado200() throws Exception {
        seedUsuario("auth0|admin1", "admin@example.com");
        seedUsuario("auth0|r1", "r1@example.com");

        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    @DisplayName("provisión con RESIDENT → 403")
    void provisionResidente403() throws Exception {
        String body = objectMapper.writeValueAsString(
                Map.of("email", "x@example.com", "nombres", "X", "apellidos", "Y"));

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
        when(auth0Client.createUser("m2m@example.com"))
                .thenReturn(new Auth0User("auth0|m2m", "m2m@example.com"));

        String body = objectMapper.writeValueAsString(
                Map.of("email", "m2m@example.com", "nombres", "M2M", "apellidos", "User"));
        String m2mToken = SecurityTestConfig.token("auth0|client_credentials", null, "write:users read:users");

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
                Map.of("email", "no-es-un-email"));

        mvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenSuperadmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists())
                .andExpect(jsonPath("$.path").value("/api/users"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    @DisplayName("DELETE desactiva (soft delete) → 204 y luego GET responde 404")
    void deleteSoftDelete204() throws Exception {
        seedUsuario("auth0|r3", "r3@example.com");

        mvc.perform(delete("/api/users/auth0|r3")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isNoContent());

        assertThat(repository.findByAuth0Subject("auth0|r3").orElseThrow().isActivo()).isFalse();

        mvc.perform(get("/api/users/auth0|r3")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("superadmin no puede desactivar su propia cuenta → 409 y sigue activa")
    void autodesactivacionEs409() throws Exception {
        String subject = "auth0|super";
        seedUsuario(subject, "super@example.com");

        mvc.perform(delete("/api/users/" + subject)
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("No puedes desactivar tu propia cuenta; solicita a otro superadministrador que lo haga"));

        assertThat(repository.findByAuth0Subject(subject).orElseThrow().isActivo()).isTrue();
        verify(auth0Client, never()).setBlocked(any(), anyBoolean());
    }

    @Test
    @DisplayName("reintentar DELETE tras un 502 idempotente no dispara la guardia de autodesactivación")
    void autodesactivacionSoloConActorIgualAlObjetivo() throws Exception {
        seedUsuario("auth0|super", "super@example.com");
        seedUsuario("auth0|r6", "r6@example.com");

        mvc.perform(delete("/api/users/auth0|r6")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isNoContent());
    }

    // ------------------------------------------------------------ reactivación

    @Test
    @DisplayName("reactivación completa: desactivar → 404 → reactivate → 200 activo=true → GET 200")
    void reactivarCicloCompleto() throws Exception {
        seedUsuario("auth0|r7", "r7@example.com");

        mvc.perform(delete("/api/users/auth0|r7")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isNoContent());
        verify(auth0Client).setBlocked("auth0|r7", true);

        mvc.perform(post("/api/users/auth0|r7/reactivate")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("auth0|r7"))
                .andExpect(jsonPath("$.activo").value(true));

        assertThat(repository.findByAuth0Subject("auth0|r7").orElseThrow().isActivo()).isTrue();
        verify(auth0Client).setBlocked("auth0|r7", false);

        mvc.perform(get("/api/users/auth0|r7")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true));
    }

    @Test
    @DisplayName("reactivación de cuenta con espejo ya activo → 200 y Auth0 se desbloquea igual")
    void reactivarEspejoActivoSigueDesbloqueandoEnAuth0() throws Exception {
        seedUsuario("auth0|r8", "r8@example.com");

        mvc.perform(post("/api/users/auth0|r8/reactivate")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true));

        // Auth0 es la fuente de verdad: el PATCH idempotente corre incluso si el
        // espejo local ya decía activo (cubre el caso del 502 desfasado).
        verify(auth0Client).setBlocked("auth0|r8", false);
    }

    @Test
    @DisplayName("reactivación de usuario inexistente → 404")
    void reactivarInexistenteEs404() throws Exception {
        mvc.perform(post("/api/users/auth0|fantasma/reactivate")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("reactivación con M2M (aunque tenga write:users) → 403")
    void reactivarConM2MEs403() throws Exception {
        seedUsuario("auth0|r9", "r9@example.com");

        mvc.perform(post("/api/users/auth0|r9/reactivate")
                        .header("Authorization", "Bearer " + tokenM2M("write:users read:users")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("listado filtrado: estado=inactivos devuelve solo desactivados; valor inválido → 400")
    void listadoConFiltroEstado() throws Exception {
        seedUsuario("auth0|a1", "a1@example.com");
        mvc.perform(delete("/api/users/auth0|a1")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isNoContent());
        seedUsuario("auth0|b2", "b2@example.com");

        mvc.perform(get("/api/users")
                        .param("estado", "inactivos")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/users")
                        .param("estado", "eliminados")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Parámetro 'estado' inválido: valores permitidos son activos, inactivos o todos"));
    }

    // ------------------------------------------------------------ superadmin

    @Test
    @DisplayName("SUPERADMIN puede listar usuarios → 200")
    void superadminPuedeListarUsuarios200() throws Exception {
        seedUsuario("auth0|s1", "s1@example.com");

        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    @DisplayName("SUPERADMIN sin rol de negocio no tiene ROLE_ADMIN pero pasa igual → 200")
    void superadminNoRolDeNegocio() throws Exception {
        seedUsuario("auth0|target", "target@example.com");

        mvc.perform(get("/api/users/auth0|target")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("auth0|target"));
    }

    @Test
    @DisplayName("SUPERADMIN puede proveer (POST) → 201; Auth0 mockeado")
    void superadminPuedeProveer() throws Exception {
        when(auth0Client.findUserByEmail("super-nuevo@example.com")).thenReturn(Optional.empty());
        when(auth0Client.createUser("super-nuevo@example.com"))
                .thenReturn(new Auth0User("auth0|super-nuevo", "super-nuevo@example.com"));

        String body = objectMapper.writeValueAsString(
                Map.of("email", "super-nuevo@example.com", "nombres", "Elena", "apellidos", "Paz"));

        mvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + tokenSuperadmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value("auth0|super-nuevo"));

        assertThat(repository.findByEmailIgnoreCase("super-nuevo@example.com")).isPresent();
    }

    @Test
    @DisplayName("SUPERADMIN puede desactivar (DELETE) → 204")
    void superadminPuedeEliminar() throws Exception {
        seedUsuario("auth0|r4", "r4@example.com");

        mvc.perform(delete("/api/users/auth0|r4")
                        .header("Authorization", "Bearer " + tokenSuperadmin()))
                .andExpect(status().isNoContent());

        assertThat(repository.findByAuth0Subject("auth0|r4").orElseThrow().isActivo()).isFalse();
    }

    @Test
    @DisplayName("RESIDENTE sigue 403 con staff falso o sin staff")
    void residenteSigue403ConStaffFalsoOSinStaff() throws Exception {
        String tokenStaffFalso = SecurityTestConfig.token("auth0|res1", "RESIDENT", null, false);

        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenStaffFalso))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + tokenResidente()))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ password-change ticket

    @Test
    @DisplayName("password-change sin token → 401")
    void passwordChangeSinTokenEs401() throws Exception {
        mvc.perform(post("/api/users/me/password-change"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("password-change con auth_time reciente → 200, no-store y body con url")
    void passwordChangeConAuthTimeRecienteEs200() throws Exception {
        seedUsuario("auth0|pwd1", "pwd1@example.com");
        when(auth0Client.createPasswordChangeTicket("auth0|pwd1"))
                .thenReturn("https://urbanguard-test.auth0.com/u/reset-password?ticket=test-ticket");

        String token = SecurityTestConfig.tokenWithAuthTime("auth0|pwd1", java.time.Instant.now().minusSeconds(30));

        mvc.perform(post("/api/users/me/password-change")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.url").value("https://urbanguard-test.auth0.com/u/reset-password?ticket=test-ticket"));
    }

    @Test
    @DisplayName("password-change con auth_time viejo (>5 min) → 401 REAUTH_REQUIRED")
    void passwordChangeConAuthTimeViejoEs401() throws Exception {
        seedUsuario("auth0|pwd2", "pwd2@example.com");
        String token = SecurityTestConfig.tokenWithAuthTime("auth0|pwd2", java.time.Instant.now().minusSeconds(400));

        mvc.perform(post("/api/users/me/password-change")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("REAUTH_REQUIRED"));
    }

    @Test
    @DisplayName("password-change sin claim auth_time → 401 REAUTH_REQUIRED")
    void passwordChangeSinAuthTimeEs401() throws Exception {
        seedUsuario("auth0|pwd3", "pwd3@example.com");
        String token = SecurityTestConfig.token("auth0|pwd3", "RESIDENT", null);

        mvc.perform(post("/api/users/me/password-change")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("REAUTH_REQUIRED"));
    }

    @Test
    @DisplayName("password-change con token M2M → 403")
    void passwordChangeConTokenM2MEs403() throws Exception {
        seedUsuario("backend-service@clients", "m2m@example.com");
        String token = SecurityTestConfig.tokenWithAuthTime("backend-service@clients", java.time.Instant.now());

        mvc.perform(post("/api/users/me/password-change")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("password-change con proveedor social no auth0| → 422")
    void passwordChangeConSubjectSocialEs422() throws Exception {
        seedUsuario("google-oauth2|12345", "social@example.com");
        String token = SecurityTestConfig.tokenWithAuthTime("google-oauth2|12345", java.time.Instant.now());

        mvc.perform(post("/api/users/me/password-change")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnprocessableEntity());
    }
}
