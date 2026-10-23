package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.repository.PatrolReportRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PatrolReportOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(PatrolReportOutboxPublisher.class);
    private final PatrolReportRepository repository;
    private final RabbitTemplate rabbit;
    private final Clock clock;
    private final String exchange;

    public PatrolReportOutboxPublisher(PatrolReportRepository repository, RabbitTemplate rabbit, Clock clock,
            @Value("${app.rabbit.exchange:urbanguard.events}") String exchange) {
        this.repository = repository;
        this.rabbit = rabbit;
        this.clock = clock;
        this.exchange = exchange;
    }

    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void publishPending() {
        Instant now = clock.instant();
        if (now == null) return;
        UUID claim = UUID.randomUUID();
        java.util.List<PatrolReportRepository.Outbox> pending;
        try { pending = repository.claimOutbox(claim, now, now.plusSeconds(60)); }
        catch (org.springframework.dao.DataAccessException ex) {
            log.debug("Base de datos no disponible para publicar eventos");
            return;
        }
        for (var event : pending) {
            try {
                CorrelationData correlation = new CorrelationData(event.eventId().toString());
                rabbit.convertAndSend(exchange, event.routingKey(), event.payload(), correlation);
                var confirm = correlation.getFuture().get(10, TimeUnit.SECONDS);
                if (!confirm.isAck() || correlation.getReturned() != null)
                    throw new IllegalStateException("RabbitMQ no confirmó la ruta");
                repository.markPublished(event.eventId(), claim, clock.instant());
            } catch (InterruptedException ex) {
                try {
                    repository.releaseClaim(event.eventId(), claim);
                } finally {
                    Thread.currentThread().interrupt();
                }
                return;
            } catch (TimeoutException | ExecutionException | RuntimeException ex) {
                repository.releaseClaim(event.eventId(), claim);
                log.warn("Publicación de reporte pendiente eventId={}", event.eventId());
            }
        }
    }

}
