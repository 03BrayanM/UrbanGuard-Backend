package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.time.Instant;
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
        long before = repository.count();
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
            assertThat(repository.count()).isEqualTo(before + 1);
            assertThat(repository.findByAuth0Subject("auth0|parallel").orElseThrow().getPublicId())
                    .isEqualTo(expected);
        }
    }

    @Test
    void photoRevisionCompareAndSwapKeepsUnSoloGanador() throws Exception {
        UUID id = service.resolveAuthenticatedSubject("auth0|photo-cas");
        assertThat(repository.findByPublicId(id).orElseThrow().getProfilePhotoRevision()).isZero();
        CyclicBarrier barrier = new CyclicBarrier(2);
        int first;
        int second;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Integer> a = executor.submit(() -> {
                barrier.await();
                return repository.replaceProfilePhoto(id, 0, "asset-a", "profiles/a", "jpg", Instant.now());
            });
            Future<Integer> b = executor.submit(() -> {
                barrier.await();
                return repository.replaceProfilePhoto(id, 0, "asset-b", "profiles/b", "png", Instant.now());
            });
            first = a.get();
            second = b.get();
        }
        assertThat(first + second).isEqualTo(1);
        var current = repository.findByPublicId(id).orElseThrow();
        assertThat(current.getProfilePhotoPublicId()).isEqualTo(first == 1 ? "profiles/a" : "profiles/b");
        assertThat(current.getProfilePhotoAssetId()).isEqualTo(first == 1 ? "asset-a" : "asset-b");
        assertThat(current.getProfilePhotoRevision()).isEqualTo(1);
        assertThat(current.getUpdatedAt()).isNotNull();
    }

    @Test
    void staleProfileMirrorCannotOverwritePhotoCas() {
        UUID id = service.resolveAuthenticatedSubject("auth0|photo-mirror-race");
        var stale = repository.findByPublicId(id).orElseThrow();
        assertThat(repository.replaceProfilePhoto(id, 0, "asset-winner", "profiles/winner", "jpg", Instant.now()))
                .isEqualTo(1);
        stale.setNombres("Nombre de Auth0");
        repository.saveAndFlush(stale);
        var current = repository.findByPublicId(id).orElseThrow();
        assertThat(current.getNombres()).isEqualTo("Nombre de Auth0");
        assertThat(current.getProfilePhotoPublicId()).isEqualTo("profiles/winner");
        assertThat(current.getProfilePhotoAssetId()).isEqualTo("asset-winner");
        assertThat(current.getProfilePhotoRevision()).isEqualTo(1);
    }
}
