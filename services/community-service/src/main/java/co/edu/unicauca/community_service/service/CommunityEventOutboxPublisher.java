package co.edu.unicauca.community_service.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import co.edu.unicauca.community_service.config.RabbitProperties;
import co.edu.unicauca.community_service.entity.CommunityEventOutboxEntity;
import co.edu.unicauca.community_service.repository.CommunityEventOutboxJpaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outbox de eventos de community: el evento se persiste en la misma transacción
 * que el cambio y un trabajo periódico lo publica con confirmación del broker.
 * Si RabbitMQ no confirma, la fila queda pendiente para el siguiente intento.
 */
@Component
public class CommunityEventOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(CommunityEventOutboxPublisher.class);
    private final CommunityEventOutboxJpaRepository outbox;
    private final RabbitTemplate rabbit;
    private final String exchange;

    public CommunityEventOutboxPublisher(CommunityEventOutboxJpaRepository outbox, RabbitTemplate rabbit,
            RabbitProperties props) {
        this.outbox = outbox;
        this.rabbit = rabbit;
        this.exchange = props.exchange();
    }

    public void enqueue(String routingKey, String payloadJson) {
        outbox.save(new CommunityEventOutboxEntity(UUID.randomUUID(), routingKey, payloadJson,
                Instant.now()));
    }

    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    @Transactional
    public void publishPending() {
        Instant now = Instant.now();
        UUID claim = UUID.randomUUID();
        List<CommunityEventOutboxEntity> pending = outbox.findPending(now, PageRequest.of(0, 20));
        for (CommunityEventOutboxEntity event : pending) {
            try {
                CommunityEventOutboxEntity locked = outbox.findById(event.eventId).orElse(null);
                if (locked == null || locked.publishedAt != null
                        || (locked.claimUntil != null && locked.claimUntil.isAfter(now))) {
                    continue;
                }
                locked.claimToken = claim;
                locked.claimUntil = now.plusSeconds(60);
                locked.attempts = locked.attempts + 1;
                outbox.save(locked);
                CorrelationData correlation = new CorrelationData(locked.eventId.toString());
                rabbit.convertAndSend(exchange, locked.routingKey, locked.payloadJson, correlation);
                var confirm = correlation.getFuture().get(10, TimeUnit.SECONDS);
                if (!confirm.isAck() || correlation.getReturned() != null) {
                    throw new IllegalStateException("RabbitMQ no confirmó la ruta");
                }
                locked.publishedAt = Instant.now();
                locked.claimToken = null;
                locked.claimUntil = null;
                outbox.save(locked);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (TimeoutException | ExecutionException | RuntimeException ex) {
                CommunityEventOutboxEntity locked = outbox.findById(event.eventId).orElse(null);
                if (locked != null && locked.claimToken != null && locked.claimToken.equals(claim)) {
                    locked.claimToken = null;
                    locked.claimUntil = null;
                    outbox.save(locked);
                }
                log.warn("Publicación de evento de community pendiente eventId={}", event.eventId, ex);
            }
        }
    }
}
