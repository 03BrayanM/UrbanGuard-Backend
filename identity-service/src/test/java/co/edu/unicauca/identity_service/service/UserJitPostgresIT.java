package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.repository.UserRepository;
import co.edu.unicauca.identity_service.support.SecurityTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Prueba JIT concurrente con restricciones y transacciones PostgreSQL reales. */
@SpringBootTest
@ActiveProfiles("test")
@Import(SecurityTestConfig.class)
@Testcontainers
class UserJitPostgresIT {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
        properties.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        properties.add("spring.flyway.enabled", () -> true);
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired
    private UserService service;

    @Autowired
    private UserRepository repository;

    @MockitoBean
    private Auth0Client auth0Client;

    @Test
    void solicitudesSimultaneasDevuelvenUnSoloUuidYUnaSolaFila() throws Exception {
        int requests = 8;
        CyclicBarrier barrier = new CyclicBarrier(requests);
        try (ExecutorService executor = Executors.newFixedThreadPool(requests)) {
            List<Callable<UUID>> calls = java.util.stream.IntStream.range(0, requests)
                    .<Callable<UUID>>mapToObj(ignored -> () -> {
                        barrier.await();
                        return service.resolveAuthenticatedSubject("auth0|parallel");
                    }).toList();
            List<Future<UUID>> results = executor.invokeAll(calls);
            UUID expected = results.getFirst().get();
            for (Future<UUID> result : results) {
                assertThat(result.get()).isEqualTo(expected);
            }
            assertThat(repository.count()).isEqualTo(1);
            assertThat(repository.findByAuth0Subject("auth0|parallel").orElseThrow().getPublicId())
                    .isEqualTo(expected);
        }
    }
}
