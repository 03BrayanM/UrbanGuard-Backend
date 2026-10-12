package co.edu.unicauca.notification_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.notification_service.client.CommunityClient;
import co.edu.unicauca.notification_service.client.CommunityClient.CommunityContext;
import co.edu.unicauca.notification_service.client.CommunityClient.MembershipView;
import co.edu.unicauca.notification_service.client.CommunityClient.PendingRequestView;
import co.edu.unicauca.notification_service.client.IdentityClient;
import co.edu.unicauca.notification_service.dto.DeregisterDeviceTokenRequest;
import co.edu.unicauca.notification_service.dto.RegisterDeviceTokenRequest;
import co.edu.unicauca.notification_service.entity.DeviceToken;
import co.edu.unicauca.notification_service.exception.ApiException;
import co.edu.unicauca.notification_service.repository.DeviceTokenRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DeviceTokenServiceTest {

	@Mock
	DeviceTokenRepository tokens;
	@Mock
	IdentityClient identity;
	@Mock
	CommunityClient community;
	@InjectMocks
	DeviceTokenService service;

	private final UUID userId = UUID.randomUUID();
	private final UUID conjuntoId = UUID.randomUUID();

	/** Contexto de community-service solo con membresías. */
	private static CommunityContext membership(MembershipView... views) {
		return new CommunityContext(List.of(views), List.of());
	}

	@Test
	void registerCreatesTokenWithMembershipRole() {
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(community.context("jwt")).thenReturn(membership(new MembershipView(conjuntoId, "RESIDENT")));
		when(tokens.findByFcmTokenAndConjuntoId("fcm-1", conjuntoId)).thenReturn(Optional.empty());

		service.register(new RegisterDeviceTokenRequest("fcm-1", "dev-1", conjuntoId), "jwt");

		ArgumentCaptor<DeviceToken> saved = ArgumentCaptor.forClass(DeviceToken.class);
		verify(tokens).save(saved.capture());
		assertThat(saved.getValue().getUserId()).isEqualTo(userId);
		assertThat(saved.getValue().getRole()).isEqualTo("RESIDENT");
		assertThat(saved.getValue().isActive()).isTrue();
	}

	@Test
	void registerReassignsTokenFromAnotherUser() {
		DeviceToken existing = DeviceToken.register(UUID.randomUUID(), conjuntoId, "GUARD", "fcm-1", "old");
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(community.context("jwt")).thenReturn(membership(new MembershipView(conjuntoId, "ADMIN")));
		when(tokens.findByFcmTokenAndConjuntoId("fcm-1", conjuntoId)).thenReturn(Optional.of(existing));

		service.register(new RegisterDeviceTokenRequest("fcm-1", "new-dev", conjuntoId), "jwt");

		assertThat(existing.getUserId()).isEqualTo(userId);
		assertThat(existing.getRole()).isEqualTo("ADMIN");
		assertThat(existing.isActive()).isTrue();
	}

	@Test
	void registerIsIdempotentForSameUser() {
		DeviceToken existing = DeviceToken.register(userId, conjuntoId, "RESIDENT", "fcm-1", "dev-1");
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(community.context("jwt")).thenReturn(membership(new MembershipView(conjuntoId, "RESIDENT")));
		when(tokens.findByFcmTokenAndConjuntoId("fcm-1", conjuntoId)).thenReturn(Optional.of(existing));

		service.register(new RegisterDeviceTokenRequest("fcm-1", "dev-1", conjuntoId), "jwt");

		verify(tokens, org.mockito.Mockito.never()).save(any());
		assertThat(existing.isActive()).isTrue();
	}

	@Test
	void registerRejectsUserOutsideConjunto() {
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(community.context("jwt")).thenReturn(membership(new MembershipView(UUID.randomUUID(), "ADMIN")));

		assertThatThrownBy(() -> service.register(new RegisterDeviceTokenRequest("fcm-1", null, conjuntoId), "jwt"))
				.isInstanceOf(ApiException.class);
	}

	@Test
	void registerRejectsMembershipWithoutBusinessRole() {
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(community.context("jwt")).thenReturn(membership(new MembershipView(conjuntoId, "VISITOR")));

		assertThatThrownBy(() -> service.register(new RegisterDeviceTokenRequest("fcm-1", null, conjuntoId), "jwt"))
				.isInstanceOf(ApiException.class);
	}

	// ---- token provisional del solicitante de vinculación ----

	@Test
	void registerAdmitsProvisionalTokenWhileTheJoinRequestIsPending() {
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(community.context("jwt")).thenReturn(new CommunityContext(List.of(),
				List.of(new PendingRequestView(conjuntoId, "PENDING"))));
		when(tokens.findByFcmTokenAndConjuntoId("fcm-1", conjuntoId)).thenReturn(Optional.empty());

		service.register(new RegisterDeviceTokenRequest("fcm-1", "dev-1", conjuntoId), "jwt");

		ArgumentCaptor<DeviceToken> saved = ArgumentCaptor.forClass(DeviceToken.class);
		verify(tokens).save(saved.capture());
		assertThat(saved.getValue().getRole()).isEqualTo(DeviceToken.PROVISIONAL_ROLE);
	}

	@Test
	void aPendingRequestInAnotherConjuntoDoesNotAuthorizeThisOne() {
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(community.context("jwt")).thenReturn(new CommunityContext(List.of(),
				List.of(new PendingRequestView(UUID.randomUUID(), "PENDING"))));

		assertThatThrownBy(() -> service.register(new RegisterDeviceTokenRequest("fcm-1", null, conjuntoId), "jwt"))
				.isInstanceOf(ApiException.class);
	}

	@Test
	void theRealMembershipRoleWinsOverAProvisionalPendingRequest() {
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(community.context("jwt")).thenReturn(new CommunityContext(
				List.of(new MembershipView(conjuntoId, "RESIDENT")),
				List.of(new PendingRequestView(conjuntoId, "PENDING"))));
		when(tokens.findByFcmTokenAndConjuntoId("fcm-1", conjuntoId)).thenReturn(Optional.empty());

		service.register(new RegisterDeviceTokenRequest("fcm-1", "dev-1", conjuntoId), "jwt");

		ArgumentCaptor<DeviceToken> saved = ArgumentCaptor.forClass(DeviceToken.class);
		verify(tokens).save(saved.capture());
		assertThat(saved.getValue().getRole()).isEqualTo("RESIDENT");
	}

	@Test
	void deregisterDeactivatesOnlyOwnedTokens() {
		DeviceToken owned = DeviceToken.register(userId, conjuntoId, "RESIDENT", "fcm-1", null);
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(tokens.findByFcmTokenAndUserIdAndActiveTrue("fcm-1", userId)).thenReturn(List.of(owned));

		service.deregister(new DeregisterDeviceTokenRequest("fcm-1"), "jwt");

		assertThat(owned.isActive()).isFalse();
	}

	@Test
	void deregisterOfForeignTokenIsSilent() {
		when(identity.currentUserId("jwt")).thenReturn(userId);
		when(tokens.findByFcmTokenAndUserIdAndActiveTrue("fcm-ajeno", userId)).thenReturn(List.of());

		service.deregister(new DeregisterDeviceTokenRequest("fcm-ajeno"), "jwt");

		// Silencioso: busca solo los tokens del portador del JWT y, al no
		// encontrar ninguno, no desactiva nada.
		verify(tokens).findByFcmTokenAndUserIdAndActiveTrue("fcm-ajeno", userId);
		verify(tokens, never()).save(any());
	}
}
