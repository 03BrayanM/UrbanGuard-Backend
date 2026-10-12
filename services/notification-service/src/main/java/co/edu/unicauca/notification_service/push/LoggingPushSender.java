package co.edu.unicauca.notification_service.push;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.notification_service.entity.NotificationDelivery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Variante del perfil {@code prototype}: no llama a Firebase, solo registra.
 * Permite trabajar sin credenciales ni red.
 */
@Component
@Profile("prototype")
public class LoggingPushSender implements PushSender {

	private static final Logger log = LoggerFactory.getLogger(LoggingPushSender.class);

	@Override
	public List<PushOutcome> sendBatch(List<PushTarget> targets, PushContent content) {
		targets.forEach(target -> log.info("push simulado titulo={} canal={} token={}",
				content.title(), content.channel(), PushSupport.truncate(target.fcmToken())));
		return targets.stream()
				.map(target -> new PushOutcome(target.tokenId(), NotificationDelivery.SENT,
						"prototype-" + UUID.randomUUID(), null))
				.toList();
	}
}
