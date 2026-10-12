package co.edu.unicauca.notification_service.push;

/**
 * Soporte de logging seguro: los tokens FCM nunca se registran completos,
 * solo sus últimos 6 caracteres.
 */
public final class PushSupport {

	private PushSupport() {
	}

	public static String truncate(String fcmToken) {
		if (fcmToken == null) {
			return "***";
		}
		if (fcmToken.length() <= 6) {
			return "***";
		}
		return "***" + fcmToken.substring(fcmToken.length() - 6);
	}
}
