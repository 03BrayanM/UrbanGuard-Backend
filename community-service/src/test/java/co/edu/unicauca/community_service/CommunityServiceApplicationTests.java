package co.edu.unicauca.community_service;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {
	"AUTH0_ISSUER_URI=https://issuer.test/",
	"AUTH0_AUDIENCE=urbanguard-test",
	"IDENTITY_SERVICE_BASE_URL=http://identity.test",
	"ACTIVATION_FIXED_CODE=0000",
	"JOIN_CODE_HMAC_SECRET=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="
})
@EnabledIfEnvironmentVariable(named = "COMMUNITY_DB_PASSWORD", matches = ".+")
class CommunityServiceApplicationTests {

	@Autowired
	private DataSource dataSource;

	@Autowired
	private Flyway flyway;

	@MockitoBean
	private JwtDecoder jwtDecoder;

	@Test
	void contextConnectsToOwnedDatabaseAndRunsFlyway() throws Exception {
		try (Connection connection = dataSource.getConnection();
			 Statement statement = connection.createStatement();
			 ResultSet result = statement.executeQuery("select current_database(), current_user")) {
			result.next();
			assertAll(
				() -> assertEquals("urbanguard_community", result.getString(1)),
				() -> assertEquals("community", result.getString(2)),
				() -> assertEquals(0, flyway.info().pending().length)
			);
		}
	}

}
