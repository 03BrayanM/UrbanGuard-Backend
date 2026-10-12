package co.edu.unicauca.community_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.response.CommunityMeResponse;
import co.edu.unicauca.community_service.dto.response.ComplexLookupResponse;
import co.edu.unicauca.community_service.dto.response.ComplexSummaryResponse;
import co.edu.unicauca.community_service.dto.response.UnitLookupResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiErrorWriter;
import co.edu.unicauca.community_service.security.SecurityConfig;
import co.edu.unicauca.community_service.service.JoinRequestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(
    controllers = CommunityController.class,
    properties = {
        "AUTH0_ISSUER_URI=https://issuer.test/",
        "AUTH0_AUDIENCE=urbanguard-test"
    })
@Import({SecurityConfig.class, ApiErrorWriter.class})
class CommunityControllerTests {

    private static final String TOKEN = "valid-token";
    private static final String SUBJECT = "auth0|resident";
    private static final UUID COMPLEX_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @MockitoBean
    private JoinRequestService service;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void lookupShouldReturn200WithComplexAndUnits() throws Exception {
        stubJwt(null);
        when(service.lookup("ABC123")).thenReturn(new ComplexLookupResponse(
                COMPLEX_ID, "Conjunto Test", "Calle 1 # 2-3", "Popayán", 2,
                List.of(new UnitLookupResponse(UUID.randomUUID(), "101"))));

        mockMvc.perform(get("/api/community/conjuntos/codigo/ABC123").with(bearerToken(TOKEN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Conjunto Test"))
            .andExpect(jsonPath("$.units[0].identifier").value("101"));
    }

    @Test
    void lookupShouldReturn404WhenTheCodeIsInvalid() throws Exception {
        stubJwt(null);
        when(service.lookup("NOPE")).thenThrow(
                new co.edu.unicauca.community_service.exception.ApiException(
                        HttpStatus.NOT_FOUND, "Código de conjunto inválido"));

        mockMvc.perform(get("/api/community/conjuntos/codigo/NOPE").with(bearerToken(TOKEN)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.message").value("Código de conjunto inválido"));
    }

    @Test
    void lookupShouldReturn200WhenTheUserHasABusinessRole() throws Exception {
        stubJwt("ADMIN");
        when(service.lookup("ABC123")).thenReturn(new ComplexLookupResponse(
                COMPLEX_ID, "Conjunto Test", "Calle 1 # 2-3", "Popayn", 2,
                List.of(new UnitLookupResponse(UUID.randomUUID(), "101"))));

        mockMvc.perform(get("/api/community/conjuntos/codigo/ABC123").with(bearerToken(TOKEN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Conjunto Test"));
    }

    @Test
    void lookupShouldReturn401WithoutAToken() throws Exception {
        mockMvc.perform(get("/api/community/conjuntos/codigo/ABC123"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void meShouldReturn200WithMembershipsAndPendingRequests() throws Exception {
        stubJwt("RESIDENT");
        when(service.me(TOKEN, SUBJECT)).thenReturn(new CommunityMeResponse(
                List.of(new ComplexSummaryResponse(COMPLEX_ID, "Conjunto Test", "Calle 1 # 2-3", "Popayán",
                        2, MembershipRole.RESIDENT, "101")),
                List.of(),
                false));

        mockMvc.perform(get("/api/community/me").with(bearerToken(TOKEN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.memberships[0].role").value("RESIDENT"))
            .andExpect(jsonPath("$.memberships[0].unit").value("101"))
            .andExpect(jsonPath("$.pendingRequests").isEmpty())
            .andExpect(jsonPath("$.tokenRefreshRequired").value(false));
    }

    @Test
    void meShouldReturn401WithoutAToken() throws Exception {
        mockMvc.perform(get("/api/community/me"))
            .andExpect(status().isUnauthorized());
    }

    private static RequestPostProcessor bearerToken(String token) {
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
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
