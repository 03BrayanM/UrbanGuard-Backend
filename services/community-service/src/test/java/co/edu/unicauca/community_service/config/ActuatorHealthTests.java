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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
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
import co.edu.unicauca.community_service.service.VisitorInvitationQueryService;
import co.edu.unicauca.community_service.service.VisitorInvitationService;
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

@SpringBootTest(properties = {
	"AUTH0_ISSUER_URI=https://issuer.test/",
	"AUTH0_AUDIENCE=urbanguard-test",
	"IDENTITY_SERVICE_BASE_URL=http://identity.test",
	"ACTIVATION_FIXED_CODE=0000",
	"JOIN_CODE_HMAC_SECRET=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
	"spring.autoconfigure.exclude="
		+ "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
		+ "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
		+ "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc
class ActuatorHealthTests {

	@MockitoBean
	private VisitorHistoryService visitorHistoryService;

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private JwtDecoder jwtDecoder;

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
	private CommunityEventOutboxPublisher communityEventOutboxPublisher;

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
