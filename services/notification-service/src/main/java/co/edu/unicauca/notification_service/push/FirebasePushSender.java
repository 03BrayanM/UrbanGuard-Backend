package co.edu.unicauca.notification_service.push;

import java.util.ArrayList;
import java.util.List;

import co.edu.unicauca.notification_service.config.SenderProperties;
import co.edu.unicauca.notification_service.entity.NotificationDelivery;
import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.AndroidNotification;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Envío real vía Firebase Cloud Messaging ({@code sendEach}, máx. 500 por
 * lote). Mapeo de respuestas: éxito → SENT; {@code UNREGISTERED} o
 * {@code INVALID_ARGUMENT} → TOKEN_INVALID (y el token se desactiva);
 * cualquier otro error por token → FAILED con su {@code error_code}. Un fallo
 * del lote completo (red, cuota, 5xx) lanza {@code TransientPushException}
 * para reintentar con backoff.
 */
@Component
@Profile("!prototype")
@ConditionalOnProperty(prefix = "app.firebase", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FirebasePushSender implements PushSender {

	private static final Logger log = LoggerFactory.getLogger(FirebasePushSender.class);

	private final FirebaseMessaging messaging;
	private final SenderProperties senderProperties;

	public FirebasePushSender(FirebaseMessaging messaging, SenderProperties senderProperties) {
		this.messaging = messaging;
		this.senderProperties = senderProperties;
	}

	@Override
	public List<PushOutcome> sendBatch(List<PushTarget> targets, PushContent content) {
		List<PushOutcome> outcomes = new ArrayList<>();
		for (List<PushTarget> chunk : partition(targets, senderProperties.batchSize())) {
			outcomes.addAll(sendChunk(chunk, content));
		}
		return outcomes;
	}

	private List<PushOutcome> sendChunk(List<PushTarget> chunk, PushContent content) {
		List<Message> messages = chunk.stream().map(target -> message(target.fcmToken(), content)).toList();
		BatchResponse response;
		try {
			response = messaging.sendEach(messages);
		} catch (FirebaseMessagingException ex) {
			throw new TransientPushException("Fallo transitorio enviando lote FCM", ex);
		} catch (RuntimeException ex) {
			throw new TransientPushException("Fallo transitorio enviando lote FCM", ex);
		}
		List<PushOutcome> outcomes = new ArrayList<>();
		for (int i = 0; i < chunk.size(); i++) {
			outcomes.add(outcome(chunk.get(i), response.getResponses().get(i)));
		}
		log.info("lote FCM enviados={} fallidos={} de={}", response.getSuccessCount(),
				response.getFailureCount(), chunk.size());
		return outcomes;
	}

	private Message message(String fcmToken, PushContent content) {
		AndroidConfig.Priority priority = "HIGH".equals(content.priority())
				? AndroidConfig.Priority.HIGH
				: AndroidConfig.Priority.NORMAL;
		return Message.builder()
				.setToken(fcmToken)
				.setNotification(Notification.builder()
						.setTitle(content.title())
						.setBody(content.body())
						.build())
				.putAllData(content.data())
				.setAndroidConfig(AndroidConfig.builder()
						.setPriority(priority)
						.setNotification(AndroidNotification.builder()
								.setChannelId(content.channel())
								.build())
						.build())
				.build();
	}

	private PushOutcome outcome(PushTarget target, com.google.firebase.messaging.SendResponse response) {
		if (response.isSuccessful()) {
			return new PushOutcome(target.tokenId(), NotificationDelivery.SENT, response.getMessageId(), null);
		}
		MessagingErrorCode code = response.getException() == null ? null
				: response.getException().getMessagingErrorCode();
		if (code == MessagingErrorCode.UNREGISTERED || code == MessagingErrorCode.INVALID_ARGUMENT) {
			return new PushOutcome(target.tokenId(), NotificationDelivery.TOKEN_INVALID, null,
					code == null ? "UNKNOWN" : code.name());
		}
		return new PushOutcome(target.tokenId(), NotificationDelivery.FAILED, null,
				code == null ? "UNKNOWN" : code.name());
	}

	private static <T> List<List<T>> partition(List<T> items, int size) {
		List<List<T>> parts = new ArrayList<>();
		for (int i = 0; i < items.size(); i += size) {
			parts.add(items.subList(i, Math.min(i + size, items.size())));
		}
		return parts;
	}
}
