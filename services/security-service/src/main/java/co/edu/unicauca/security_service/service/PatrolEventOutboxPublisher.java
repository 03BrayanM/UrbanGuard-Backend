package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PatrolEventOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(PatrolEventOutboxPublisher.class);
    private final PatrolEventOutboxJpaRepository outbox;
    private final RabbitTemplate rabbit;
    private final Clock clock;
    private final String exchange;

    public PatrolEventOutboxPublisher(PatrolEventOutboxJpaRepository outbox, RabbitTemplate rabbit, Clock clock,
            @Value("${app.rabbit.exchange:urbanguard.events}") String exchange) {
        this.outbox = outbox;
        this.rabbit = rabbit;
        this.clock = clock;
        this.exchange = exchange;
    }

    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    @Transactional
    public void publishPending() {
        Instant now = clock.instant();
        if (now == null) {
            return;
        }
        UUID claim = UUID.randomUUID();
        List<PatrolEventOutboxEntity> pending = outbox.findPending(now, PageRequest.of(0, 20));
        for (PatrolEventOutboxEntity event : pending) {
            try {
                PatrolEventOutboxEntity locked = outbox.findById(event.eventId).orElse(null);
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
                locked.publishedAt = clock.instant();
                locked.claimToken = null;
                locked.claimUntil = null;
                outbox.save(locked);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (TimeoutException | ExecutionException | RuntimeException ex) {
                PatrolEventOutboxEntity locked = outbox.findById(event.eventId).orElse(null);
                if (locked != null && locked.claimToken != null && locked.claimToken.equals(claim)) {
                    locked.claimToken = null;
                    locked.claimUntil = null;
                    outbox.save(locked);
                }
                log.warn("Publicación de evento patrol pendiente eventId={}", event.eventId, ex);
            }
        }
    }
}
