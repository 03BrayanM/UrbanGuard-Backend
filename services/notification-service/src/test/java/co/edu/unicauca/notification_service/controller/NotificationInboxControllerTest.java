package co.edu.unicauca.notification_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.notification_service.client.CommunityClient;
import co.edu.unicauca.notification_service.client.IdentityClient;
import co.edu.unicauca.notification_service.config.SecurityConfig;
import co.edu.unicauca.notification_service.entity.InboxNotification;
import co.edu.unicauca.notification_service.exception.ApiErrorWriter;
import co.edu.unicauca.notification_service.exception.GlobalExceptionHandler;
import co.edu.unicauca.notification_service.repository.InboxNotificationRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = NotificationInboxController.class, properties = {
		"AUTH0_ISSUER_URI=https://issuer.test/",
		"AUTH0_AUDIENCE=urbanguard-test"
})
@Import({SecurityConfig.class, GlobalExceptionHandler.class, ApiErrorWriter.class})
class NotificationInboxControllerTest {

	@Autowired
	MockMvc mvc;
	@MockitoBean
	JwtDecoder jwtDecoder;
	@MockitoBean
	InboxNotificationRepository inbox;
	@MockitoBean
	IdentityClient identity;
	@MockitoBean
	CommunityClient community;

	private static final UUID USER_ID = UUID.randomUUID();
	private static final UUID CONJUNTO = UUID.randomUUID();

	@Test
	void rejectsMissingToken() throws Exception {
		mvc.perform(get("/api/notifications").param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void requiresConjuntoId() throws Exception {
		authenticate();

		mvc.perform(get("/api/notifications").header("Authorization", "Bearer valido"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400));
	}

	@Test
	void rejectsCallerThatIsNotMemberOfTheConjunto() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(
				new CommunityClient.CommunityContext(
						List.of(new CommunityClient.MembershipView(UUID.randomUUID(), "ADMIN")), List.of()));

		mvc.perform(get("/api/notifications")
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isForbidden());

		verify(inbox, never()).findForUser(any(), any(), any(), any());
	}

	@Test
	void listsOnlyTheRequestedConjuntoWithAndroidContract() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification notification = InboxNotification.forRole(UUID.randomUUID(), CONJUNTO, "ADMIN",
				"Ronda incompleta", "Cuerpo", "PUSH", "HIGH", null, "/rondas/1", Instant.parse("2026-10-29T01:00:00Z"));
		when(inbox.findForUser(eq(CONJUNTO), eq(USER_ID), eq("ADMIN"), any()))
				.thenReturn(new PageImpl<>(List.of(notification), PageRequest.of(0, 20), 1));

		mvc.perform(get("/api/notifications")
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].conjuntoId").value(CONJUNTO.toString()))
				.andExpect(jsonPath("$.items[0].read").value(false))
				.andExpect(jsonPath("$.items[0].readAt").doesNotExist())
				.andExpect(jsonPath("$.items[0].createdAt").exists())
				.andExpect(jsonPath("$.totalPages").value(1))
				.andExpect(jsonPath("$.last").value(true));
	}

	@Test
	void unreadCountUsesResolvedUserIdAndRole() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("GUARD"));
		when(inbox.countUnread(CONJUNTO, USER_ID, "GUARD")).thenReturn(4L);

		mvc.perform(get("/api/notifications/unread-count")
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.unreadCount").value(4));
	}

	@Test
	void marksNotificationReadWhenItBelongsToTheContext() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification notification = InboxNotification.forRole(UUID.randomUUID(), CONJUNTO, "ADMIN",
				"Titulo", "Cuerpo", "PUSH", "HIGH", null, null, Instant.now());
		when(inbox.findByIdAndComplexId(notification.getId(), CONJUNTO)).thenReturn(Optional.of(notification));

		mvc.perform(patch("/api/notifications/{id}/leida", notification.getId())
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNoContent());

		ArgumentCaptor<InboxNotification> saved = ArgumentCaptor.forClass(InboxNotification.class);
		verify(inbox).save(saved.capture());
		assertThat(saved.getValue().getUserId()).isEqualTo(USER_ID);
		assertThat(saved.getValue().getRole()).isNull();
		assertThat(saved.getValue().getEventId()).isEqualTo(notification.getEventId());
		assertThat(saved.getValue().getReadAt()).isNotNull();
	}

	@Test
	void notificationOutsideTheContextIsNotFound() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		UUID id = UUID.randomUUID();
		when(inbox.findByIdAndComplexId(id, CONJUNTO)).thenReturn(Optional.empty());

		mvc.perform(patch("/api/notifications/{id}/leida", id)
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNotFound());
	}

	@Test
	void marksAllReadForTheRequestedConjunto() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		when(inbox.findSharedWithoutCopyForUser(CONJUNTO, USER_ID, "ADMIN")).thenReturn(List.of());

		mvc.perform(patch("/api/notifications/leidas")
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNoContent());

		verify(inbox).markAllReadForUser(eq(CONJUNTO), eq(USER_ID), any());
	}

	@Test
	void listsUnreadOnly() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification notification = InboxNotification.forUser(UUID.randomUUID(), CONJUNTO, USER_ID,
				"Ronda", "Cuerpo", "PUSH", "HIGH", null, null, Instant.now());
		when(inbox.findUnreadForUser(eq(CONJUNTO), eq(USER_ID), eq("ADMIN"), any()))
				.thenReturn(new PageImpl<>(List.of(notification), PageRequest.of(0, 20), 1));

		mvc.perform(get("/api/notifications")
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString())
				.param("unread", "true"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].title").value("Ronda"));
	}

	@Test
	void markReadWithNullUserIdUsesRole() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("VIGILANTE"));
		InboxNotification notification = InboxNotification.forRole(UUID.randomUUID(), CONJUNTO, "VIGILANTE",
				"Titulo", "Cuerpo", "PUSH", "HIGH", null, null, Instant.now());
		when(inbox.findByIdAndComplexId(notification.getId(), CONJUNTO)).thenReturn(Optional.of(notification));

		mvc.perform(patch("/api/notifications/{id}/leida", notification.getId())
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNoContent());

		verify(inbox).save(any(InboxNotification.class));
	}

	@Test
	void markReadForDifferentRoleReturnsNotFound() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification notification = InboxNotification.forRole(UUID.randomUUID(), CONJUNTO, "GUARD",
				"Titulo", "Cuerpo", "PUSH", "HIGH", null, null, Instant.now());
		when(inbox.findByIdAndComplexId(notification.getId(), CONJUNTO)).thenReturn(Optional.of(notification));

		mvc.perform(patch("/api/notifications/{id}/leida", notification.getId())
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNotFound());
	}

	@Test
	void markReadForConjuntoNotificationIsAllowed() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification notification = InboxNotification.forConjunto(UUID.randomUUID(), CONJUNTO, "Aviso",
				"General", "PUSH", "MEDIUM", null, null, Instant.now());
		when(inbox.findByIdAndComplexId(notification.getId(), CONJUNTO)).thenReturn(Optional.of(notification));

		mvc.perform(patch("/api/notifications/{id}/leida", notification.getId())
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNoContent());

		verify(inbox).save(any(InboxNotification.class));
	}

	@Test
	void markReadUserNotificationOnlyUpdatesThatRow() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification notification = InboxNotification.forUser(UUID.randomUUID(), CONJUNTO, USER_ID,
				"Titulo", "Cuerpo", "PUSH", "HIGH", null, null, Instant.now());
		when(inbox.findByIdAndComplexId(notification.getId(), CONJUNTO)).thenReturn(Optional.of(notification));

		mvc.perform(patch("/api/notifications/{id}/leida", notification.getId())
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNoContent());

		verify(inbox).save(notification);
		assertThat(notification.getReadAt()).isNotNull();
		verify(inbox, never()).existsByEventIdAndUserId(any(), any());
	}

	@Test
	void markReadSharedWithExistingCopyDoesNotDuplicate() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification notification = InboxNotification.forRole(UUID.randomUUID(), CONJUNTO, "ADMIN",
				"Titulo", "Cuerpo", "PUSH", "HIGH", null, null, Instant.now());
		when(inbox.findByIdAndComplexId(notification.getId(), CONJUNTO)).thenReturn(Optional.of(notification));
		when(inbox.existsByEventIdAndUserId(notification.getEventId(), USER_ID)).thenReturn(true);

		mvc.perform(patch("/api/notifications/{id}/leida", notification.getId())
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNoContent());

		verify(inbox, never()).save(any(InboxNotification.class));
	}

	@Test
	void markAllReadCreatesPerUserCopiesForSharedNotifications() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification shared = InboxNotification.forConjunto(UUID.randomUUID(), CONJUNTO, "Aviso",
				"General", "PUSH", "HIGH", null, null, Instant.now());
		when(inbox.findSharedWithoutCopyForUser(CONJUNTO, USER_ID, "ADMIN")).thenReturn(List.of(shared));

		mvc.perform(patch("/api/notifications/leidas")
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isNoContent());

		verify(inbox).markAllReadForUser(eq(CONJUNTO), eq(USER_ID), any());
		ArgumentCaptor<InboxNotification> saved = ArgumentCaptor.forClass(InboxNotification.class);
		verify(inbox).save(saved.capture());
		assertThat(saved.getValue().getUserId()).isEqualTo(USER_ID);
		assertThat(saved.getValue().getRole()).isNull();
		assertThat(saved.getValue().getEventId()).isEqualTo(shared.getEventId());
		assertThat(saved.getValue().getReadAt()).isNotNull();
	}

	@Test
	void sharedNotificationWithLegacyReadAtIsReportedUnread() throws Exception {
		authenticate();
		when(identity.currentUserId("valido")).thenReturn(USER_ID);
		when(community.context("valido")).thenReturn(context("ADMIN"));
		InboxNotification notification = InboxNotification.forRole(UUID.randomUUID(), CONJUNTO, "ADMIN",
				"Ronda incompleta", "Cuerpo", "PUSH", "HIGH", null, "/rondas/1", Instant.parse("2026-10-29T01:00:00Z"));
		notification.markRead();
		notification.markRead();
		when(inbox.findForUser(eq(CONJUNTO), eq(USER_ID), eq("ADMIN"), any()))
				.thenReturn(new PageImpl<>(List.of(notification), PageRequest.of(0, 20), 1));

		mvc.perform(get("/api/notifications")
				.header("Authorization", "Bearer valido")
				.param("conjuntoId", CONJUNTO.toString()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].read").value(false))
				.andExpect(jsonPath("$.items[0].readAt").doesNotExist());
	}

	private void authenticate() {
		when(jwtDecoder.decode("valido")).thenReturn(jwt("valido"));
	}

	private CommunityClient.CommunityContext context(String role) {
		return new CommunityClient.CommunityContext(
				List.of(new CommunityClient.MembershipView(CONJUNTO, role)), List.of());
	}

	private Jwt jwt(String value) {
		Instant now = Instant.now();
		return Jwt.withTokenValue(value)
				.header("alg", "RS256")
				.subject("auth0|test-user")
				.audience(List.of("urbanguard-test"))
				.issuedAt(now)
				.expiresAt(now.plusSeconds(300))
				.build();
	}
}
