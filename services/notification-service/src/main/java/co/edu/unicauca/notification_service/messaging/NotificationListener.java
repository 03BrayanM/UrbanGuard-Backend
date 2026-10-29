package co.edu.unicauca.notification_service.messaging;

import co.edu.unicauca.notification_service.service.InboxService;
import co.edu.unicauca.notification_service.service.NotificationDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Consume {@code notifications.queue}. No valida JWT: el broker se protege con
 * credenciales y vhost propios del servicio. Un mensaje inválido no se
 * reintenta (DLQ directo); un fallo transitorio se reintenta con backoff y
 * luego cae a la DLQ.
 */
@Component
public class NotificationListener {

	private static final Logger log = LoggerFactory.getLogger(NotificationListener.class);

	private final NotificationDispatcher dispatcher;
	private final InboxService inboxService;
	private final ObjectMapper mapper;

	public NotificationListener(NotificationDispatcher dispatcher, InboxService inboxService, ObjectMapper mapper) {
		this.dispatcher = dispatcher;
		this.inboxService = inboxService;
		this.mapper = mapper;
	}

	@RabbitListener(queues = "${app.rabbit.queue}", containerFactory = "retryContainerFactory")
	public void onMessage(String payload) {
		EventContract.DomainEvent event;
		try {
			event = EventContract.parse(payload, mapper);
		} catch (InvalidEventException ex) {
			// Sin reintentos y sin el cuerpo completo en el log.
			log.warn("evento inválido descartado motivo={}", ex.getReason());
			throw new AmqpRejectAndDontRequeueException(ex.getReason(), ex);
		}
		inboxService.persist(event);
		dispatcher.dispatch(event);
	}
}
