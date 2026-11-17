package co.edu.unicauca.community_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.response.JoinRequestResponse;
import co.edu.unicauca.community_service.entity.JoinRequestStatus;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiErrorWriter;
import co.edu.unicauca.community_service.security.SecurityConfig;
import co.edu.unicauca.community_service.service.JoinRequestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(
    controllers = JoinRequestController.class,
    properties = {
        "AUTH0_ISSUER_URI=https://issuer.test/",
        "AUTH0_AUDIENCE=urbanguard-test"
    })
@Import({SecurityConfig.class, ApiErrorWriter.class})
class JoinRequestControllerTests {

    private static final String TOKEN = "valid-token";
    private static final String SUBJECT = "auth0|applicant";
    private static final String BASE_PATH = "/api/community/solicitudes-vinculacion";
    private static final UUID REQUEST_ID = UUID.fromString("6b1c9f22-3f0a-4a3e-9b8f-1d2c3e4f5a6b");
    private static final UUID COMPLEX_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID UNIT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @MockitoBean
    private JoinRequestService service;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void createShouldReturn201WithTheMappedRequest() throws Exception {
        stubJwt(null);
        JoinRequestResponse response = responseFixture();
        when(service.toResponse(any())).thenReturn(response);

        mockMvc.perform(post(BASE_PATH)
                .with(bearerToken(TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"complexId":"%s","unitId":"%s","codigo":"K7M3PX"}
                        """.formatted(COMPLEX_ID, UNIT_ID)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(REQUEST_ID.toString()))
            .andExpect(jsonPath("$.applicantName").value("Ana Snapshot"))
            .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void createShouldReturn400WhenBodyIsMissingRequiredFields() throws Exception {
        stubJwt(null);

        mockMvc.perform(post(BASE_PATH)
                .with(bearerToken(TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Cuerpo de la petición inválido"));
    }

    @Test
    void createShouldReturn400WithGenericMessageWhenCodeIsMissing() throws Exception {
        stubJwt(null);

        mockMvc.perform(post(BASE_PATH)
                .with(bearerToken(TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"complexId":"%s","unitId":"%s"}
                        """.formatted(COMPLEX_ID, UNIT_ID)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Cuerpo de la petición inválido"));
        verify(service, never()).create(any(), any());
    }

    @Test
    void createShouldReturn400WithGenericMessageWhenCodeIsBlank() throws Exception {
        stubJwt(null);

        mockMvc.perform(post(BASE_PATH)
                .with(bearerToken(TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"complexId":"%s","unitId":"%s","codigo":"   "}
                        """.formatted(COMPLEX_ID, UNIT_ID)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Cuerpo de la petición inválido"));
        verify(service, never()).create(any(), any());
    }

    @Test
    void createShouldReturn201WhenTheUserHasABusinessRole() throws Exception {
        stubJwt("RESIDENT");
        JoinRequestResponse response = responseFixture();
        when(service.toResponse(any())).thenReturn(response);

        mockMvc.perform(post(BASE_PATH)
                .with(bearerToken(TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"complexId":"%s","unitId":"%s","codigo":"K7M3PX"}
                        """.formatted(COMPLEX_ID, UNIT_ID)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(REQUEST_ID.toString()));
    }

    @Test
    void listShouldReturn200AndDefaultToPendingWhenNoStatusIsProvided() throws Exception {
        stubJwt(null);
        when(service.listForAdmin("PENDING", TOKEN)).thenReturn(List.of(responseFixture()));

        mockMvc.perform(get(BASE_PATH).with(bearerToken(TOKEN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(REQUEST_ID.toString()));
    }

    @Test
    void listShouldAcceptStatusCaseInsensitively() throws Exception {
        stubJwt("ADMIN");
        when(service.listForAdmin("approved", TOKEN)).thenReturn(List.of());

        mockMvc.perform(get(BASE_PATH).param("estado", "approved").with(bearerToken(TOKEN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void listShouldReturn400WhenStatusIsNotSupported() throws Exception {
        stubJwt("ADMIN");

        mockMvc.perform(get(BASE_PATH).param("estado", "CANCELLED").with(bearerToken(TOKEN)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Estado no soportado"));
        verify(service, never()).listForAdmin(any(), any());
    }

    @Test
    void listShouldReturn401WithoutAToken() throws Exception {
        mockMvc.perform(get(BASE_PATH))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void approveShouldReturn200WithTheMappedRequest() throws Exception {
        stubJwt("ADMIN");
        when(service.toResponse(any())).thenReturn(responseFixture());

        mockMvc.perform(patch(BASE_PATH + "/" + REQUEST_ID + "/aprobar").with(bearerToken(TOKEN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(REQUEST_ID.toString()));
        verify(service).approve(REQUEST_ID, TOKEN, SUBJECT);
    }

    @Test
    void approveShouldReturn404WhenTheRequestDoesNotExist() throws Exception {
        stubJwt("ADMIN");
        when(service.approve(eq(REQUEST_ID), eq(TOKEN), eq(SUBJECT)))
                .thenThrow(new co.edu.unicauca.community_service.exception.ApiException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Solicitud no encontrada"));

        mockMvc.perform(patch(BASE_PATH + "/" + REQUEST_ID + "/aprobar").with(bearerToken(TOKEN)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message").value("Solicitud no encontrada"));
    }

    @Test
    void rejectShouldReturn204AndForwardTheReason() throws Exception {
        stubJwt("ADMIN");

        mockMvc.perform(patch(BASE_PATH + "/" + REQUEST_ID + "/rechazar")
                .with(bearerToken(TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reason":"Documentación incompleta"}
                        """))
            .andExpect(status().isNoContent());
        verify(service).reject(REQUEST_ID, TOKEN, "Documentación incompleta");
    }

    @Test
    void rejectShouldReturn204WithNullReasonWhenNoBodyIsSent() throws Exception {
        stubJwt("ADMIN");

        mockMvc.perform(patch(BASE_PATH + "/" + REQUEST_ID + "/rechazar").with(bearerToken(TOKEN)))
            .andExpect(status().isNoContent());
        verify(service).reject(REQUEST_ID, TOKEN, null);
    }

    @Test
    void rejectShouldReturn400WhenReasonExceedsTheMaximumLength() throws Exception {
        stubJwt("ADMIN");

        mockMvc.perform(patch(BASE_PATH + "/" + REQUEST_ID + "/rechazar")
                .with(bearerToken(TOKEN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reason":"%s"}
                        """.formatted("x".repeat(501))))
            .andExpect(status().isBadRequest());
        verify(service, never()).reject(any(), any(), any());
    }

    private static RequestPostProcessor bearerToken(String token) {
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
    }

    private JoinRequestResponse responseFixture() {
        return new JoinRequestResponse(REQUEST_ID, UUID.randomUUID(), COMPLEX_ID, UNIT_ID, "101",
                "Conjunto Test", "Ana Snapshot", "ana@example.com", Instant.now(),
                JoinRequestStatus.PENDING, false, false);
    }

    private void stubJwt(String role) {
        Instant now = Instant.now();
        Jwt.Builder builder = Jwt.withTokenValue(TOKEN)
                .header("alg", "RS256")
                .subject(SUBJECT)
                .audience(List.of("urbanguard-test"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300));
        if (role != null) {
            builder.claim("https://urbanguard.com/rol", role);
        }
        when(jwtDecoder.decode(TOKEN)).thenReturn(builder.build());
    }
}
