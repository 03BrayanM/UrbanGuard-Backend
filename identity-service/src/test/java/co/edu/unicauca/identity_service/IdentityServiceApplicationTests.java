package co.edu.unicauca.identity_service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Smoke test: el contexto de Spring (beans, configuración, seguridad, JPA) carga
 * con el perfil de test (H2). No dispara red hacia Auth0.
 */
@SpringBootTest
@ActiveProfiles("test")
class IdentityServiceApplicationTests {

	@Test
	void contextLoads() {
	}
}