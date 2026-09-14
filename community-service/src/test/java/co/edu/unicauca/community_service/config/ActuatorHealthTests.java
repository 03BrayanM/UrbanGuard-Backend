package co.edu.unicauca.community_service.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import co.edu.unicauca.community_service.service.ComplexCreationTransaction;

@SpringBootTest(properties = {
	"AUTH0_ISSUER_URI=https://issuer.test/",
	"AUTH0_AUDIENCE=urbanguard-test",
	"IDENTITY_SERVICE_BASE_URL=http://identity.test",
	"ACTIVATION_FIXED_CODE=0000",
	"spring.autoconfigure.exclude="
		+ "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
		+ "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
		+ "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc
class ActuatorHealthTests {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private JwtDecoder jwtDecoder;

	@MockitoBean
	private ComplexCreationTransaction creation;

	@Test
	void healthIsPublicAndDoesNotExposeSensitiveDetails() throws Exception {
		mockMvc.perform(get("/actuator/health"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("UP"))
			.andExpect(jsonPath("$.details").doesNotExist())
			.andExpect(jsonPath("$.components").doesNotExist());
	}

	@Test
	void healthSubpathsAreNotPublic() throws Exception {
		mockMvc.perform(get("/actuator/health/liveness"))
			.andExpect(status().isUnauthorized());
	}
}
