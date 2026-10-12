package co.edu.unicauca.notification_service.push;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.notification_service.config.FirebaseProperties;
import co.edu.unicauca.notification_service.entity.NotificationDelivery;
import org.junit.jupiter.api.Test;

class PushSupportTest {

	@Test
	void truncatesTokensLeavingOnlyLastSixChars() {
		assertThat(PushSupport.truncate("abcdefghij")).isEqualTo("***efghij");
		assertThat(PushSupport.truncate("abc")).isEqualTo("***");
		assertThat(PushSupport.truncate(null)).isEqualTo("***");
	}

	@Test
	void firebaseConfigFailsFastWithoutCredentials() {
		FirebaseConfig config = new FirebaseConfig();
		try {
			config.firebaseMessaging(new FirebaseProperties(true, " ", null));
			assertThat(false).as("debió fallar sin ruta de credenciales").isTrue();
		} catch (IllegalStateException ex) {
			assertThat(ex.getMessage()).contains("credentials-path");
		}
	}

	@Test
	void firebaseConfigFailsFastWithUnreadableFile() {
		FirebaseConfig config = new FirebaseConfig();
		try {
			config.firebaseMessaging(new FirebaseProperties(true, "/no/existe/service-account.json", null));
			assertThat(false).as("debió fallar con fichero ilegible").isTrue();
		} catch (IllegalStateException ex) {
			assertThat(ex.getMessage()).contains("/no/existe/service-account.json");
		}
	}

	@Test
	void loggingSenderNeverCallsFirebase() {
		LoggingPushSender sender = new LoggingPushSender();

		List<PushSender.PushOutcome> outcomes = sender.sendBatch(
				List.of(new PushSender.PushTarget(UUID.randomUUID(), "fcm-token-largo-123456")),
				new PushSender.PushContent("t", "b", Map.of(), "visitors", "HIGH"));

		assertThat(outcomes).hasSize(1);
		assertThat(outcomes.get(0).status()).isEqualTo(NotificationDelivery.SENT);
	}
}
