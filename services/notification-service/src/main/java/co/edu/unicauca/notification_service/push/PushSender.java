package co.edu.unicauca.notification_service.push;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Envío push aislado detrás de una interfaz: la implementación real usa el
 * Firebase Admin SDK y las pruebas usan un simulado o la variante de perfil
 * {@code prototype} que solo registra. Nunca se usan FCM Topics: la audiencia
 * siempre se resuelve a tokens y se envía por lotes.
 */
public interface PushSender {

	List<PushOutcome> sendBatch(List<PushTarget> targets, PushContent content);

	record PushTarget(UUID tokenId, String fcmToken) {
	}

	record PushContent(String title, String body, Map<String, String> data, String channel, String priority) {
	}

	record PushOutcome(UUID tokenId, String status, String fcmMessageId, String errorCode) {
	}

	/** Fallo transitorio de todo el lote (FCM 5xx, cuota, red): se reintenta. */
	class TransientPushException extends RuntimeException {
		public TransientPushException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
