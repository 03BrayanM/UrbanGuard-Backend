package co.edu.unicauca.community_service.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import co.edu.unicauca.community_service.service.VisitorInvitationService;
import co.edu.unicauca.community_service.service.VisitorInvitationQueryService;
import co.edu.unicauca.community_service.service.VisitorInvitationTransaction;
import co.edu.unicauca.community_service.service.VisitorInvitationValidationService;
import co.edu.unicauca.community_service.service.VisitorInvitationValidationTransaction;
import co.edu.unicauca.community_service.service.VisitorHistoryService;
import co.edu.unicauca.community_service.service.PqrsService;
import co.edu.unicauca.community_service.service.PqrsTransaction;
import co.edu.unicauca.community_service.service.PqrsQueryService;
import co.edu.unicauca.community_service.service.PqrsAdminQueryService;
import co.edu.unicauca.community_service.service.PqrsStatusUpdateService;
import co.edu.unicauca.community_service.service.PqrsStatusUpdateTransaction;
import co.edu.unicauca.community_service.repository.AnnouncementAttachmentRepository;
import co.edu.unicauca.community_service.repository.AnnouncementRepository;
import co.edu.unicauca.community_service.repository.JoinCodeRepository;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.OwnerTenantRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import co.edu.unicauca.community_service.service.ComplexCreationTransaction;
import co.edu.unicauca.community_service.service.CommunityEventOutboxPublisher;
import co.edu.unicauca.community_service.service.ComplexListingService;
import co.edu.unicauca.community_service.service.ComplexOnboardingService;
import co.edu.unicauca.community_service.service.JoinCodeService;
import co.edu.unicauca.community_service.service.JoinCodeRotationTransaction;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.sun.net.httpserver.HttpServer;

@SpringBootTest(properties = {
	"IDENTITY_SERVICE_BASE_URL=http://identity.test",
	"ACTIVATION_FIXED_CODE=0000",
	"JOIN_CODE_HMAC_SECRET=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
	"spring.autoconfigure.exclude="
		+ "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
		+ "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
		+ "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(JwtDecoderValidationTests.TestController.class)
class JwtDecoderValidationTests {

	@MockitoBean
	private VisitorHistoryService visitorHistoryService;

	@MockitoBean
	private VisitorInvitationService visitorInvitationService;

	@MockitoBean
	private VisitorInvitationQueryService visitorInvitationQueryService;

	@MockitoBean
	private VisitorInvitationTransaction visitorInvitationTransaction;

	@MockitoBean
	private VisitorInvitationValidationService visitorInvitationValidationService;

	@MockitoBean
	private VisitorInvitationValidationTransaction visitorInvitationValidationTransaction;

	@MockitoBean
	private PqrsService pqrsService;

	@MockitoBean
	private PqrsTransaction pqrsTransaction;

	@MockitoBean
	private PqrsQueryService pqrsQueryService;

	@MockitoBean
	private PqrsAdminQueryService pqrsAdminQueryService;

	@MockitoBean
	private PqrsStatusUpdateService pqrsStatusUpdateService;

	@MockitoBean
	private PqrsStatusUpdateTransaction pqrsStatusUpdateTransaction;

	@MockitoBean
	private ComplexCreationTransaction creation;

	@MockitoBean
	private ComplexOnboardingService complexOnboardingService;

	@MockitoBean
	private ComplexListingService complexListingService;

	@MockitoBean
	private JoinCodeService joinCodeService;

	@MockitoBean
	private JoinCodeRotationTransaction joinCodeRotationTransaction;

	@MockitoBean
	private AnnouncementRepository announcementRepository;

	@MockitoBean
	private AnnouncementAttachmentRepository announcementAttachmentRepository;

	@MockitoBean
	private PlatformTransactionManager transactionManager;

	@MockitoBean
	private JoinCodeRepository joinCodeRepository;

	@MockitoBean
	private JoinRequestRepository joinRequestRepository;

	@MockitoBean
	private ResidentialComplexRepository residentialComplexRepository;

	@MockitoBean
	private UnitRepository unitRepository;

	@MockitoBean
	private MembershipRepository membershipRepository;

	@MockitoBean
	private OwnerTenantRepository ownerTenantRepository;

	@MockitoBean
	private CommunityEventOutboxPublisher communityEventOutboxPublisher;

	private static final String ISSUER = "https://issuer.test/";
	private static final String AUDIENCE = "urbanguard-test";
	private static final String KEY_ID = "test-key";
	private static final KeyPair SIGNING_KEY = generateRsaKeyPair();
	private static final HttpServer JWKS_SERVER = startJwksServer();

	@Autowired
	private MockMvc mockMvc;

	@DynamicPropertySource
	static void jwtProperties(DynamicPropertyRegistry registry) {
		registry.add("AUTH0_ISSUER_URI", () -> ISSUER);
		registry.add("AUTH0_AUDIENCE", () -> AUDIENCE);
		registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
			() -> "http://127.0.0.1:" + JWKS_SERVER.getAddress().getPort() + "/jwks.json");
	}

	@AfterAll
	static void stopJwksServer() {
		JWKS_SERVER.stop(0);
	}

	@Test
	void acceptsValidSignatureIssuerExpirationAndAudience() throws Exception {
		mockMvc.perform(requestWithToken(token(SIGNING_KEY, ISSUER, AUDIENCE, Instant.now().plusSeconds(300))))
			.andExpect(status().isOk());
	}

	@Test
	void rejectsIncorrectIssuer() throws Exception {
		mockMvc.perform(requestWithToken(token(SIGNING_KEY, "https://wrong-issuer.test/", AUDIENCE,
				Instant.now().plusSeconds(300))))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void rejectsIncorrectAudience() throws Exception {
		mockMvc.perform(requestWithToken(token(SIGNING_KEY, ISSUER, "wrong-audience",
				Instant.now().plusSeconds(300))))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void rejectsExpiredToken() throws Exception {
		mockMvc.perform(requestWithToken(token(SIGNING_KEY, ISSUER, AUDIENCE,
				Instant.now().minusSeconds(120))))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void rejectsTokenSignedWithDifferentKey() throws Exception {
		mockMvc.perform(requestWithToken(token(generateRsaKeyPair(), ISSUER, AUDIENCE,
				Instant.now().plusSeconds(300))))
			.andExpect(status().isUnauthorized());
	}

	private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder requestWithToken(
		String token) {
		return get("/test/protected").header("Authorization", "Bearer " + token);
	}

	private static String token(KeyPair keyPair, String issuer, String audience, Instant expiresAt) {
		RSAKey rsaKey = rsaKey(keyPair, KEY_ID);
		JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(rsaKey)));
		Instant now = Instant.now();
		Instant issuedAt = expiresAt.isBefore(now) ? expiresAt.minusSeconds(300) : now.minusSeconds(1);
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(issuer)
			.subject("auth0|test-user")
			.audience(List.of(audience))
			.issuedAt(issuedAt)
			.expiresAt(expiresAt)
			.build();
		JwsHeader headers = JwsHeader.with(SignatureAlgorithm.RS256).keyId(KEY_ID).build();

		return encoder.encode(JwtEncoderParameters.from(headers, claims)).getTokenValue();
	}

	private static HttpServer startJwksServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			String jwks = new JWKSet(rsaKey(SIGNING_KEY, KEY_ID).toPublicJWK()).toString();
			server.createContext("/jwks.json", exchange -> {
				byte[] body = jwks.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				try (var response = exchange.getResponseBody()) {
					response.write(body);
				}
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new IllegalStateException("Could not start local JWKS server", exception);
		}
	}

	private static RSAKey rsaKey(KeyPair keyPair, String keyId) {
		return new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
			.privateKey((RSAPrivateKey) keyPair.getPrivate())
			.keyID(keyId)
			.build();
	}

	private static KeyPair generateRsaKeyPair() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			return generator.generateKeyPair();
		} catch (Exception exception) {
			throw new IllegalStateException("Could not create test RSA key pair", exception);
		}
	}

	@RestController
	static class TestController {

		@GetMapping("/test/protected")
		String protectedResource() {
			return "ok";
		}
	}
}
