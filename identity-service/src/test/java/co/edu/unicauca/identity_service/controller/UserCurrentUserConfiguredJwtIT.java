package co.edu.unicauca.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import co.edu.unicauca.identity_service.repository.UserRepository;
import co.edu.unicauca.identity_service.support.SecurityTestConfig;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Verifica el JwtDecoder autoconfigurado con JWKS local, sin tenant externo. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UserCurrentUserConfiguredJwtIT {

    private static final HttpServer jwksServer = startJwksServer();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository repository;

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> SecurityTestConfig.ISSUER);
        properties.add("spring.security.oauth2.resourceserver.jwt.audiences", () -> SecurityTestConfig.AUDIENCE);
        properties.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/jwks");
    }

    @Test
    void decoderRealValidaFirmaIssuerYAudience() throws Exception {
        String valid = SecurityTestConfig.token("auth0|configured", null, null);
        String wrongIssuer = SecurityTestConfig.tokenWithIssuerAndAudience(
                "auth0|wrong-issuer", null, null,
                "https://otro-issuer.example/", SecurityTestConfig.AUDIENCE);
        String wrongAudience = SecurityTestConfig.tokenWithIssuerAndAudience(
                "auth0|wrong-audience", null, null,
                SecurityTestConfig.ISSUER, "https://otra-api.example/");

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + valid))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + wrongIssuer))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + wrongAudience))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + SecurityTestConfig.tokenFirmaInvalida()))
                .andExpect(status().isUnauthorized());

        assertThat(repository.count()).isEqualTo(1);
    }

    @AfterAll
    static void stopJwksServer() {
        jwksServer.stop(0);
    }

    private static HttpServer startJwksServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/jwks", exchange -> {
                byte[] body = SecurityTestConfig.publicJwksJson().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var stream = exchange.getResponseBody()) {
                    stream.write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("No se pudo iniciar el JWKS local de prueba", exception);
        }
    }
}
