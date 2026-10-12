package co.edu.unicauca.notification_service.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.notification_service.config.SenderProperties;
import co.edu.unicauca.notification_service.entity.NotificationDelivery;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.SendResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FirebasePushSenderTest {

	@Mock
	FirebaseMessaging messaging;
	@Mock
	SenderProperties senderProperties;
	@InjectMocks
	FirebasePushSender sender;

	private PushSender.PushContent content() {
		return new PushSender.PushContent("Visita en portería", "Un visitante espera",
				Map.of("deepLink", "urbanguard://visitors/1"), "visitors", "HIGH");
	}

	private PushSender.PushTarget target() {
		return new PushSender.PushTarget(UUID.randomUUID(), "fcm-token-abc");
	}

	@Test
	void mapsSuccessInvalidAndFailedResponses() throws Exception {
		BatchResponse batch = mock(BatchResponse.class);
		SendResponse ok = mock(SendResponse.class);
		when(ok.isSuccessful()).thenReturn(true);
		when(ok.getMessageId()).thenReturn("projects/p/messages/m1");
		SendResponse invalid = mock(SendResponse.class);
		when(invalid.isSuccessful()).thenReturn(false);
		FirebaseMessagingException unregistered = mock(FirebaseMessagingException.class);
		when(unregistered.getMessagingErrorCode()).thenReturn(MessagingErrorCode.UNREGISTERED);
		when(invalid.getException()).thenReturn(unregistered);
		SendResponse failed = mock(SendResponse.class);
		when(failed.isSuccessful()).thenReturn(false);
		FirebaseMessagingException unavailable = mock(FirebaseMessagingException.class);
		when(unavailable.getMessagingErrorCode()).thenReturn(MessagingErrorCode.UNAVAILABLE);
		when(failed.getException()).thenReturn(unavailable);
		when(batch.getResponses()).thenReturn(List.of(ok, invalid, failed));
		when(batch.getSuccessCount()).thenReturn(1);
		when(batch.getFailureCount()).thenReturn(2);
		when(messaging.sendEach(anyList())).thenReturn(batch);
		when(senderProperties.batchSize()).thenReturn(500);

		List<PushSender.PushOutcome> outcomes = sender.sendBatch(
				List.of(target(), target(), target()), content());

		assertThat(outcomes).extracting(PushSender.PushOutcome::status)
				.containsExactly(NotificationDelivery.SENT, NotificationDelivery.TOKEN_INVALID,
						NotificationDelivery.FAILED);
		assertThat(outcomes.get(0).fcmMessageId()).isEqualTo("projects/p/messages/m1");
		assertThat(outcomes.get(1).errorCode()).isEqualTo("UNREGISTERED");
		assertThat(outcomes.get(2).errorCode()).isEqualTo("UNAVAILABLE");
	}

	@Test
	void mapsInvalidArgumentAndUnknownFailures() throws Exception {
		BatchResponse batch = mock(BatchResponse.class);
		SendResponse invalidArg = mock(SendResponse.class);
		when(invalidArg.isSuccessful()).thenReturn(false);
		FirebaseMessagingException badArg = mock(FirebaseMessagingException.class);
		when(badArg.getMessagingErrorCode()).thenReturn(MessagingErrorCode.INVALID_ARGUMENT);
		when(invalidArg.getException()).thenReturn(badArg);
		SendResponse unknown = mock(SendResponse.class);
		when(unknown.isSuccessful()).thenReturn(false);
		when(unknown.getException()).thenReturn(null);
		when(batch.getResponses()).thenReturn(List.of(invalidArg, unknown));
		when(messaging.sendEach(anyList())).thenReturn(batch);
		when(senderProperties.batchSize()).thenReturn(500);

		List<PushSender.PushOutcome> outcomes = sender.sendBatch(
				List.of(target(), target()),
				new PushSender.PushContent("t", "b", Map.of(), "patrol", "NORMAL"));

		assertThat(outcomes).extracting(PushSender.PushOutcome::status)
				.containsExactly(NotificationDelivery.TOKEN_INVALID, NotificationDelivery.FAILED);
		assertThat(outcomes.get(0).errorCode()).isEqualTo("INVALID_ARGUMENT");
		assertThat(outcomes.get(1).errorCode()).isEqualTo("UNKNOWN");
	}

	@Test
	void chunksBatchesByConfiguredSize() throws Exception {
		SendResponse response = mock(SendResponse.class);
		when(response.isSuccessful()).thenReturn(true);
		BatchResponse batch = mock(BatchResponse.class);
		when(batch.getResponses()).thenReturn(List.of(response, response, response));
		when(messaging.sendEach(anyList())).thenReturn(batch);
		when(senderProperties.batchSize()).thenReturn(2);

		sender.sendBatch(List.of(target(), target(), target()), content());

		ArgumentCaptor<List<com.google.firebase.messaging.Message>> sent =
				ArgumentCaptor.forClass(List.class);
		verify(messaging, times(2)).sendEach(sent.capture());
		assertThat(sent.getAllValues()).extracting(List::size).containsExactly(2, 1);
	}

	@Test
	void batchFailureIsTransient() throws Exception {
		when(messaging.sendEach(anyList())).thenThrow(new RuntimeException("red caída"));
		when(senderProperties.batchSize()).thenReturn(500);

		assertThatThrownBy(() -> sender.sendBatch(List.of(target()), content()))
				.isInstanceOf(PushSender.TransientPushException.class);
	}
}
