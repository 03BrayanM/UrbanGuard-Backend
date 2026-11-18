package co.edu.unicauca.notification_service.controller;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.notification_service.client.CommunityClient;
import co.edu.unicauca.notification_service.client.IdentityClient;
import co.edu.unicauca.notification_service.entity.InboxNotification;
import co.edu.unicauca.notification_service.exception.ApiException;
import co.edu.unicauca.notification_service.repository.InboxNotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bandeja de notificaciones in-app del usuario autenticado.
 *
 * <p>El JWT de Auth0 no trae {@code conjunto_id} ni un {@code sub} UUID: el
 * {@code sub} es {@code auth0|...}. Por eso el contexto se resuelve en el
 * servidor, igual que en {@code DeviceTokenService}: {@code user_id} desde
 * identity-service y el rol vigente desde la membresía de community-service.
 *
 * <p>El {@code conjuntoId} es obligatorio porque un usuario puede pertenecer a
 * varios conjuntos y la bandeja nunca debe mezclar avisos entre ellos.
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationInboxController {

	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 100;

	private final InboxNotificationRepository inbox;
	private final IdentityClient identity;
	private final CommunityClient community;

	public NotificationInboxController(InboxNotificationRepository inbox, IdentityClient identity,
			CommunityClient community) {
		this.inbox = inbox;
		this.identity = identity;
		this.community = community;
	}

	@GetMapping
	@PreAuthorize("isAuthenticated()")
	@Transactional(readOnly = true)
	public NotificationPageDto list(@AuthenticationPrincipal Jwt jwt,
			@RequestParam("conjuntoId") UUID conjuntoId,
			@RequestParam(value = "page", defaultValue = "0") int page,
			@RequestParam(value = "size", defaultValue = "20") int size,
			@RequestParam(value = "unread", required = false) Boolean unread) {
		UserContext context = context(jwt, conjuntoId);
		Pageable pageable = PageRequest.of(Math.max(page, 0), safePageSize(size));
		Page<InboxNotification> result = Boolean.TRUE.equals(unread)
				? inbox.findUnreadForUser(conjuntoId, context.userId(), context.role(), pageable)
				: inbox.findForUser(conjuntoId, context.userId(), context.role(), pageable);
		List<NotificationItemDto> items = result.getContent().stream().map(NotificationInboxController::toDto)
				.toList();
		return new NotificationPageDto(items, result.getNumber(), result.getSize(), result.getTotalElements(),
				result.getTotalPages(), result.isLast());
	}

	@GetMapping("/unread-count")
	@PreAuthorize("isAuthenticated()")
	@Transactional(readOnly = true)
	public UnreadCountDto unreadCount(@AuthenticationPrincipal Jwt jwt,
			@RequestParam("conjuntoId") UUID conjuntoId) {
		UserContext context = context(jwt, conjuntoId);
		return new UnreadCountDto(inbox.countUnread(conjuntoId, context.userId(), context.role()));
	}

	@PatchMapping("/{id}/leida")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("isAuthenticated()")
	@Transactional
	public void markRead(@AuthenticationPrincipal Jwt jwt,
			@RequestParam("conjuntoId") UUID conjuntoId,
			@PathVariable UUID id) {
		UserContext context = context(jwt, conjuntoId);
		InboxNotification notification = inbox.findByIdAndComplexId(id, conjuntoId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Notificación no encontrada"));
		if (!belongsToContext(notification, context)) {
			throw new ApiException(HttpStatus.NOT_FOUND, "Notificación no encontrada");
		}
		if (notification.getUserId() != null) {
			notification.markRead();
			inbox.save(notification);
		} else if (!inbox.existsByEventIdAndUserId(notification.getEventId(), context.userId())) {
			inbox.save(notification.readCopyFor(context.userId(), Instant.now()));
		}
	}

	@PatchMapping("/leidas")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("isAuthenticated()")
	@Transactional
	public void markAllRead(@AuthenticationPrincipal Jwt jwt,
			@RequestParam("conjuntoId") UUID conjuntoId) {
		UserContext context = context(jwt, conjuntoId);
		Instant now = Instant.now();
		inbox.markAllReadForUser(conjuntoId, context.userId(), now);
		for (InboxNotification notification : inbox.findSharedWithoutCopyForUser(conjuntoId, context.userId(),
				context.role())) {
			inbox.save(notification.readCopyFor(context.userId(), now));
		}
	}

	/**
	 * Resuelve el {@code user_id} interno y el rol vigente para el conjunto
	 * solicitado. Si el usuario no es miembro, responde 403.
	 */
	private UserContext context(Jwt jwt, UUID conjuntoId) {
		String token = jwt.getTokenValue();
		UUID userId = identity.currentUserId(token);
		String role = community.context(token).memberships().stream()
				.filter(membership -> conjuntoId.equals(membership.id()))
				.map(CommunityClient.MembershipView::role)
				.findFirst()
				.orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN,
						"El usuario no pertenece al conjunto indicado"));
		return new UserContext(userId, role);
	}

	private static boolean belongsToContext(InboxNotification notification, UserContext context) {
		if (notification.getUserId() != null) {
			return notification.getUserId().equals(context.userId());
		}
		if (notification.getRole() != null) {
			return notification.getRole().equals(context.role());
		}
		return true;
	}

	private static int safePageSize(int size) {
		if (size <= 0) {
			return DEFAULT_PAGE_SIZE;
		}
		return Math.min(size, MAX_PAGE_SIZE);
	}

	private static NotificationItemDto toDto(InboxNotification n) {
		Instant readAt = n.getUserId() == null ? null : n.getReadAt();
		return new NotificationItemDto(n.getId().toString(), n.getTitle(), n.getBody(), n.getChannel(),
				n.getPriority(), n.getDataJson(), n.getDeepLink(), n.getComplexId().toString(),
				readAt != null, readAt, n.getCreatedAt());
	}

	private record UserContext(UUID userId, String role) {
	}

	public record NotificationPageDto(List<NotificationItemDto> items, int page, int size, long totalElements,
			int totalPages, boolean last) {
	}

	public record NotificationItemDto(String id, String title, String body, String channel, String priority,
			String data, String deepLink, String conjuntoId, boolean read, Instant readAt, Instant createdAt) {
	}

	public record UnreadCountDto(long unreadCount) {
	}
}
