package co.edu.unicauca.identity_service.client.auth0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import co.edu.unicauca.identity_service.config.Auth0Properties;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class Auth0ClientTest {

    private static final MediaType JSON = MediaType.APPLICATION_JSON;
    private static final String BASE_URL = "https://test.domain";

    private ObjectMapper objectMapper;
    private MockRestServiceServer server;
    private Auth0Client client;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        RestClient.Builder serverBuilder = RestClient.builder();
        server = MockRestServiceServer.bindTo(serverBuilder).build();
        RestClient.Builder builder = mock(RestClient.Builder.class, AdditionalAnswers.delegatesTo(serverBuilder));
        doReturn(builder).when(builder).requestFactory(any(ClientHttpRequestFactory.class));
        client = new Auth0Client(properties("rol_admin", "rol_resident", "rol_guard"), objectMapper, builder);
    }

    @AfterEach
    void tearDown() {
        server.verify();
    }

    @Test
    void encuentraUsuarioPorEmailYUsaElNombreDeMetadata() {
        expectToken();
        expectPath(HttpMethod.GET, "/users-by-email",
                "[{\"user_id\":\"auth0|1\",\"email\":\"user@example.com\",\"user_metadata\":{\"name\":\"Nombre\"}}]");

        var result = client.findUserByEmail("user@example.com");

        assertThat(result).isPresent();
        assertThat(result.orElseThrow().userId()).isEqualTo("auth0|1");
        assertThat(result.orElseThrow().email()).isEqualTo("user@example.com");
        assertThat(result.orElseThrow().name()).isEqualTo("Nombre");
    }

    @Test
    void devuelveVacioCuandoNoHayUsuariosPorEmail() {
        expectToken();
        expectPath(HttpMethod.GET, "/users-by-email", "[]");

        assertThat(client.findUserByEmail("missing@example.com")).isEmpty();
    }

    @Test
    void creaUsuarioYConservaElEmailDevuelto() {
        expectToken();
        expectPath(HttpMethod.POST, "/api/v2/users",
                "{\"user_id\":\"auth0|new\",\"email\":\"new@example.com\"}");

        Auth0Client.Auth0User user = client.createUser("new@example.com");

        assertThat(user.userId()).isEqualTo("auth0|new");
        assertThat(user.email()).isEqualTo("new@example.com");
        assertThat(user.name()).isNull();
    }

    @Test
    void creaUsuarioConNombreCompletoYPasswordExplicitos() {
        expectToken();
        server.expect(pathPartMatcher("/api/v2/users"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"name\":\"Carlos Andres Perez\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("\"username\""))))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"password\":\"3001234567\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"email\":\"guard@example.com\"")))
                .andRespond(withSuccess(
                        "{\"user_id\":\"auth0|guard\",\"email\":\"guard@example.com\"}", JSON));

        Auth0Client.Auth0User user = client.createUser("guard@example.com", "Carlos Andres Perez", "3001234567");

        assertThat(user.userId()).isEqualTo("auth0|guard");
        assertThat(user.email()).isEqualTo("guard@example.com");
    }

    @Test
    void recortaElNombreEnBlancoYNoLoEnvia() {
        expectToken();
        server.expect(pathPartMatcher("/api/v2/users"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("\"name\""))))
                .andRespond(withSuccess(
                        "{\"user_id\":\"auth0|guard\",\"email\":\"guard@example.com\"}", JSON));

        client.createUser("guard@example.com", "   ", "3001234567");
    }

    @Test
    void usaElEmailSolicitadoCuandoAuth0NoLoDevuelve() {
        expectToken();
        expectPath(HttpMethod.POST, "/api/v2/users", "{\"user_id\":\"auth0|new\"}");

        Auth0Client.Auth0User user = client.createUser("new@example.com");

        assertThat(user.email()).isEqualTo("new@example.com");
    }

    @Test
    void encuentraPerfilPorSubjectYDevuelveVacioParaCuerpoVacio() {
        expectToken();
        expectPath(HttpMethod.GET, "/api/v2/users/", "");

        assertThat(client.findUserBySubject("auth0|missing")).isEmpty();
    }

    @Test
    void obtieneNombreDeProfileCuandoMetadataNoTieneNombre() {
        expectToken();
        expectPath(HttpMethod.GET, "/api/v2/users/",
                "{\"user_id\":\"auth0|1\",\"email\":\"user@example.com\",\"user_metadata\":\"no-map\",\"name\":\"Perfil\"}");

        Auth0Client.Auth0User user = client.findUserBySubject("auth0|1").orElseThrow();

        assertThat(user.name()).isEqualTo("Perfil");
    }

    @Test
    void usaProfileCuandoElNombreDeMetadataEsBlanco() {
        expectToken();
        expectPath(HttpMethod.GET, "/api/v2/users/",
                "{\"user_id\":\"auth0|1\",\"email\":\"user@example.com\",\"user_metadata\":{\"name\":\"  \"},\"name\":\"Perfil\"}");

        Auth0Client.Auth0User user = client.findUserBySubject("auth0|1").orElseThrow();

        assertThat(user.name()).isEqualTo("Perfil");
    }

    @Test
    void bloqueaYDesbloqueaUsuarios() {
        expectToken();
        expectPath(HttpMethod.PATCH, "/api/v2/users/", "{}");
        expectPath(HttpMethod.PATCH, "/api/v2/users/", "{}");

        client.setBlocked("auth0|1", true);
        client.setBlocked("auth0|1", false);
    }

    @Test
    void asignaLosTresRolesGlobales() {
        expectToken();
        expectPath(HttpMethod.POST, "/roles", "{}");
        expectPath(HttpMethod.POST, "/roles", "{}");
        expectPath(HttpMethod.POST, "/roles", "{}");

        client.assignUserRole("auth0|1", "RESIDENT");
        client.assignUserRole("auth0|1", "GUARD");
        client.assignUserRole("auth0|1", "ADMIN");
    }

    @Test
    void rechazaRolDesconocidoOCuyoIdNoEstaConfigurado() {
        Auth0Client noResident = new Auth0Client(
                properties("rol_admin", null, "rol_guard"), objectMapper, RestClient.builder());
        Auth0Exception unknownRole = new Auth0Exception(HttpStatus.BAD_GATEWAY, "unknown");
        assertThatThrownBy(() -> noResident.assignUserRole("auth0|1", "UNKNOWN"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(exception.getCode()).isEqualTo("MISSING_ROLE_ID");
                });
        assertThat(unknownRole.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void creaOrganizacionYRechazaIdInvalido() {
        expectToken();
        expectPath(HttpMethod.POST, "/api/v2/organizations", "{\"id\":\"org_1\"}");
        expectPath(HttpMethod.POST, "/api/v2/organizations", "{\"id\":\"\"}");

        assertThat(client.createOrganization("c_org", "Conjunto")).isEqualTo("org_1");
        assertThatThrownBy(() -> client.createOrganization("c_org", "Conjunto"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> assertThat(((Auth0Exception) error).getCode())
                        .isEqualTo("MISSING_ORGANIZATION_ID"));
    }

    @Test
    void encuentraOrganizacionEnLaPrimeraPagina() {
        expectToken();
        expectPath(HttpMethod.GET, "/api/v2/organizations",
                "[{\"name\":\"otra\",\"id\":\"org_1\"},{\"name\":\"c_org\",\"id\":\"org_2\"}]");

        assertThat(client.findOrganizationIdByName("c_org")).contains("org_2");
    }

    @Test
    void terminaLaBusquedaCuandoLaPaginaEsMenorQueElLimite() {
        expectToken();
        expectPath(HttpMethod.GET, "/api/v2/organizations", "[]");

        assertThat(client.findOrganizationIdByName("c_org")).isEmpty();
    }

    @Test
    void paginaHastaEncontrarLaOrganizacion() throws Exception {
        expectToken();
        List<Map<String, Object>> firstPage = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            firstPage.add(Map.of("name", "otra-" + i, "id", "id-" + i));
        }
        expectPage(HttpMethod.GET, 0, objectMapper.writeValueAsString(firstPage));
        expectPage(HttpMethod.GET, 1, "[{\"name\":\"c_org\",\"id\":\"org_2\"}]");

        assertThat(client.findOrganizationIdByName("c_org")).contains("org_2");
    }

    @Test
    void buscaMiembroEnLaPaginaSiguiente() throws Exception {
        expectToken();
        List<Map<String, Object>> firstPage = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            firstPage.add(Map.of("user_id", "auth0|other-" + i));
        }
        expectPage(HttpMethod.GET, 0, objectMapper.writeValueAsString(firstPage));
        expectPage(HttpMethod.GET, 1, "[{\"user_id\":\"auth0|target\"}]");

        assertThat(client.isOrganizationMember("org_1", "auth0|target")).isTrue();
    }

    @Test
    void buscaEnPaginasCompletasHastaConfirmarQueNoExisteElMiembro() throws Exception {
        expectToken();
        List<Map<String, Object>> firstPage = new ArrayList<>();
        List<Map<String, Object>> secondPage = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            firstPage.add(Map.of("user_id", "auth0|first-" + i));
            secondPage.add(Map.of("user_id", "auth0|second-" + i));
        }
        expectPage(HttpMethod.GET, 0, objectMapper.writeValueAsString(firstPage));
        expectPage(HttpMethod.GET, 1, objectMapper.writeValueAsString(secondPage));
        expectPage(HttpMethod.GET, 2, "[]");

        assertThat(client.isOrganizationMember("org_1", "auth0|missing")).isFalse();
    }

    @Test
    void eliminaOrganizacionYAdministraMiembros() {
        expectToken();
        expectPath(HttpMethod.DELETE, "/api/v2/organizations/", "");
        expectPath(HttpMethod.GET, "/members", "[{\"user_id\":\"auth0|1\"}]");
        expectPath(HttpMethod.GET, "/members", "[{\"user_id\":\"auth0|otro\"}]");
        expectPath(HttpMethod.POST, "/members", "{}");
        expectPath(HttpMethod.POST, "/roles", "{}");

        client.deleteOrganization("org_1");
        assertThat(client.isOrganizationMember("org_1", "auth0|1")).isTrue();
        assertThat(client.isOrganizationMember("org_1", "auth0|1")).isFalse();
        client.addOrganizationMember("org_1", "auth0|1");
        client.assignOrganizationRole("org_1", "auth0|1", "rol_resident");
    }

    @Test
    void eliminaMiembroDeOrganizacionConBodyYRespuesta204() {
        expectToken();
        server.expect(requestTo(BASE_URL + "/api/v2/organizations/org_1/members"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(content().contentTypeCompatibleWith(JSON))
                .andExpect(content().json("{\"members\":[\"auth0|1\"]}"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        client.removeOrganizationMember("org_1", "auth0|1");
    }

    @Test
    void mapeaErroresAlEliminarMiembroDeOrganizacion() {
        expectToken();
        expectError(HttpMethod.DELETE, "/api/v2/organizations/org_1/members",
                HttpStatus.FORBIDDEN, "{\"message\":\"Insufficient scope\"}");

        assertThatThrownBy(() -> client.removeOrganizationMember("org_1", "auth0|1"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(exception.getMessage()).isEqualTo("Insufficient scope");
                });
    }

    @Test
    void cacheaElTokenYUsaExpiracionPorDefectoParaTextoNoNumerico() {
        expectToken("{\"access_token\":\"cached\",\"expires_in\":\"no-number\"}");
        expectPath(HttpMethod.GET, "/users-by-email", "[]");
        expectPath(HttpMethod.GET, "/users-by-email", "[]");

        assertThat(client.findUserByEmail("one@example.com")).isEmpty();
        assertThat(client.findUserByEmail("two@example.com")).isEmpty();
    }

    @Test
    void rechazaTokenSinAccessToken() {
        expectToken("{}");

        assertThatThrownBy(() -> client.findUserByEmail("user@example.com"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(exception.getCode()).isEqualTo("MISSING_TOKEN");
                });
    }

    @Test
    void convierteErroresDeAuth0ConMensajeYErrorCode() {
        expectToken();
        expectError(HttpMethod.GET, "/users-by-email", HttpStatus.BAD_REQUEST,
                "{\"message\":\"mensaje de Auth0\",\"errorCode\":\"E42\"}");

        assertThatThrownBy(() -> client.findUserByEmail("user@example.com"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(exception.getMessage()).isEqualTo("mensaje de Auth0");
                    assertThat(exception.getCode()).isEqualTo("E42");
                });
    }

    @Test
    void convierteCodigoB0001EnConflicto() {
        expectToken();
        expectError(HttpMethod.GET, "/users-by-email", HttpStatus.CONFLICT,
                "{\"message\":\"duplicado\",\"code\":\"B0001\"}");

        assertThatThrownBy(() -> client.findUserByEmail("user@example.com"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> assertThat(((Auth0Exception) error).getStatus())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void conservaMensajeGenericoParaCuerpoNoJson() {
        expectToken();
        expectError(HttpMethod.GET, "/users-by-email", HttpStatus.BAD_GATEWAY, "respuesta no json");

        assertThatThrownBy(() -> client.findUserByEmail("user@example.com"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getMessage()).contains("status 502");
                    assertThat(exception.getCode()).isNull();
                });
    }

    @Test
    void convierteFalloDeTransporteEn503() {
        server.expect(requestTo(BASE_URL + "/oauth/token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withException(new IOException("timeout")));

        assertThatThrownBy(() -> client.findUserByEmail("user@example.com"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(exception.getCode()).isEqualTo("AUTH0_UNAVAILABLE");
                    assertThat(exception.getCause()).isNotNull();
                });
    }

    @Test
    void generaPasswordTemporalCuandoElIndicadoEstaEnBlanco() {
        expectToken();
        server.expect(pathPartMatcher("/api/v2/users"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("\"name\""))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("\"password\":\"\""))))
                .andRespond(withSuccess("{\"user_id\":\"auth0|guard\"}", JSON));

        Auth0Client.Auth0User user = client.createUser("guard@example.com", null, "   ");

        assertThat(user.userId()).isEqualTo("auth0|guard");
    }

    @Test
    void rechazaIdentificadorDeOrganizacionNoTextual() {
        expectToken();
        expectPath(HttpMethod.POST, "/api/v2/organizations", "{\"id\":42}");

        assertThatThrownBy(() -> client.createOrganization("c_org", "Conjunto"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> assertThat(((Auth0Exception) error).getCode())
                        .isEqualTo("MISSING_ORGANIZATION_ID"));
    }

    @Test
    void descartaOrganizacionesCuyoIdNoSirve() {
        expectToken();
        expectPath(HttpMethod.GET, "/api/v2/organizations",
                "[{\"name\":\"c_org\",\"id\":null},{\"name\":\"c_org\",\"id\":\"  \"}]");

        assertThat(client.findOrganizationIdByName("c_org")).isEmpty();
    }

    @Test
    void agotaElNumeroMaximoDePaginas() throws Exception {
        expectToken();
        List<Map<String, Object>> page = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            page.add(Map.of("name", "otra-" + i, "id", "id-" + i));
        }
        String body = objectMapper.writeValueAsString(page);
        for (int p = 0; p < 10; p++) {
            expectPage(HttpMethod.GET, p, body);
        }

        assertThat(client.findOrganizationIdByName("c_org")).isEmpty();
    }

    @Test
    void rechazaRolConIdentificadorEnBlanco() {
        Auth0Client noAdmin = new Auth0Client(
                properties("   ", "rol_resident", "rol_guard"), objectMapper, RestClient.builder());

        assertThatThrownBy(() -> noAdmin.assignUserRole("auth0|1", "ADMIN"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> assertThat(((Auth0Exception) error).getCode())
                        .isEqualTo("MISSING_ROLE_ID"));
    }

    @Test
    void usaElNombreDelPerfilCuandoLaMetadataNoLoTrae() {
        expectToken();
        expectPath(HttpMethod.GET, "/api/v2/users/",
                "{\"user_id\":\"auth0|1\",\"email\":\"user@example.com\",\"user_metadata\":{},\"name\":\"Perfil\"}");

        assertThat(client.findUserBySubject("auth0|1").orElseThrow().name()).isEqualTo("Perfil");
    }

    @Test
    void omiteElNombreCuandoNoApareceEnMetadataNiPerfil() {
        expectToken();
        expectPath(HttpMethod.GET, "/api/v2/users/",
                "{\"user_id\":\"auth0|1\",\"email\":\"user@example.com\",\"user_metadata\":{}}");

        assertThat(client.findUserBySubject("auth0|1").orElseThrow().name()).isNull();
    }

    @Test
    void devuelveVacioCuandoElListadoPorEmailVieneEnBlanco() {
        expectToken();
        expectPath(HttpMethod.GET, "/users-by-email", "");

        assertThat(client.findUserByEmail("user@example.com")).isEmpty();
    }

    @Test
    void renuevaElTokenDeGestionCuandoYaExpiro() {
        expectToken("{\"access_token\":\"primero\",\"expires_in\":0}");
        expectPath(HttpMethod.GET, "/users-by-email", "[]");
        expectToken("{\"access_token\":\"segundo\",\"expires_in\":3600}");
        expectPath(HttpMethod.GET, "/users-by-email", "[]");

        assertThat(client.findUserByEmail("one@example.com")).isEmpty();
        assertThat(client.findUserByEmail("two@example.com")).isEmpty();
    }

    @Test
    void conservaMensajeGenericoCuandoElErrorNoTraeMessageNiCode() {
        expectToken();
        expectError(HttpMethod.GET, "/users-by-email", HttpStatus.UNAUTHORIZED,
                "{\"statusCode\":401,\"error\":\"invalid_token\"}");

        assertThatThrownBy(() -> client.findUserByEmail("user@example.com"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(exception.getMessage()).contains("status 401");
                    assertThat(exception.getCode()).isNull();
                });
    }

    @Test
    void creaTicketDeCambioDePasswordExitosamente() {
        expectToken();
        server.expect(pathPartMatcher("/api/v2/tickets/password-change"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"user_id\":\"auth0|user123\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"ttl_sec\":300")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"mark_email_as_verified\":false")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("\"email\""))))
                .andRespond(withSuccess("{\"ticket\":\"https://test.domain/u/reset-password?ticket=sec123\"}", JSON));

        String ticketUrl = client.createPasswordChangeTicket("auth0|user123");

        assertThat(ticketUrl).isEqualTo("https://test.domain/u/reset-password?ticket=sec123");
    }

    @Test
    void fallaSiRespuestaDeAuth0NoContieneTicket() {
        expectToken();
        server.expect(pathPartMatcher("/api/v2/tickets/password-change"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{}", JSON));

        assertThatThrownBy(() -> client.createPasswordChangeTicket("auth0|user123"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(exception.getCode()).isEqualTo("MISSING_TICKET");
                });
    }

    @Test
    void fallaSiAuth0Responde500EnTicketsYNoFiltraDatos() {
        expectToken();
        expectError(HttpMethod.POST, "/api/v2/tickets/password-change", HttpStatus.INTERNAL_SERVER_ERROR,
                "{\"message\":\"Error interno en Auth0\",\"errorCode\":\"INTERNAL_ERROR\"}");

        assertThatThrownBy(() -> client.createPasswordChangeTicket("auth0|user123"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(exception.getMessage()).isEqualTo("Error interno en Auth0");
                    assertThat(exception.getMessage()).doesNotContain("ticket");
                });
    }

    @Test
    void fallaCon503SiHayErrorDeTransporteAlCrearTicket() {
        expectToken();
        server.expect(pathPartMatcher("/api/v2/tickets/password-change"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withException(new IOException("Timeout de conexión")));

        assertThatThrownBy(() -> client.createPasswordChangeTicket("auth0|user123"))
                .isInstanceOf(Auth0Exception.class)
                .satisfies(error -> {
                    Auth0Exception exception = (Auth0Exception) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(exception.getCode()).isEqualTo("AUTH0_UNAVAILABLE");
                });
    }

    @Test
    void validaQueUserIdNoEsteEnBlancoAlCrearTicket() {
        assertThatThrownBy(() -> client.createPasswordChangeTicket("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void solicitaRecuperacionConLaConexionDatabaseYClientIdPublico() {
        server.expect(requestTo(BASE_URL + "/dbconnections/change_password"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(request -> assertThat(request.getHeaders().getFirst("Authorization")).isNull())
                .andExpect(content().json("""
                        {"client_id":"password-reset-client","email":"user@example.com",
                         "connection":"conn"}
                        """))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("client_secret"))))
                .andRespond(withSuccess("We've just sent you an email.", MediaType.TEXT_PLAIN));

        client.requestPasswordReset(" user@example.com ");
    }

    @Test
    void noSolicitaPasswordResetCuandoFaltaElClientIdPublico() {
        Auth0Client unconfigured = new Auth0Client(
                new Auth0Properties("test.domain", "client", "secret", "audience", "conn",
                        Duration.ofSeconds(3), "admin", "resident", "guard", null, null,
                        Duration.ofSeconds(300), ""),
                objectMapper,
                RestClient.builder());

        assertThatThrownBy(() -> unconfigured.requestPasswordReset("user@example.com"))
                .isInstanceOf(Auth0Exception.class)
                .hasMessageContaining("no está configurada");
    }

    private void expectToken() {
        expectToken("{\"access_token\":\"token\",\"expires_in\":3600}");
    }

    private void expectToken(String body) {
        server.expect(requestTo(BASE_URL + "/oauth/token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(body, JSON));
    }

    private void expectPath(HttpMethod httpMethod, String pathPart, String body) {
        server.expect(pathPartMatcher(pathPart))
                .andExpect(method(httpMethod))
                .andRespond(withSuccess(body, JSON));
    }

    private void expectPage(HttpMethod httpMethod, int page, String body) {
        server.expect(request -> {
                    assertThat(request.getURI().getPath()).contains("/api/v2/organizations");
                    assertThat(request.getURI().getQuery()).contains("per_page=100", "page=" + page);
                })
                .andExpect(method(httpMethod))
                .andRespond(withSuccess(body, JSON));
    }

    private void expectError(HttpMethod httpMethod, String pathPart, HttpStatus status, String body) {
        server.expect(pathPartMatcher(pathPart))
                .andExpect(method(httpMethod))
                .andRespond(withStatus(status).body(body).contentType(JSON));
    }

    private RequestMatcher pathPartMatcher(String pathPart) {
        return request -> assertThat(request.getURI().getPath()).contains(pathPart);
    }

    private static Auth0Properties properties(String admin, String resident, String guard) {
        return new Auth0Properties("test.domain", "client", "secret", "audience", "conn",
                Duration.ofSeconds(3), admin, resident, guard, null, null, Duration.ofSeconds(300),
                "password-reset-client");
    }
}
