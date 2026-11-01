package co.edu.unicauca.community_service.messaging;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.RejectedExecutionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import co.edu.unicauca.community_service.config.RabbitProperties;
import tools.jackson.databind.ObjectMapper;

@Component
public class AnnouncementPublishedPublisher {

    private static final Logger log = LoggerFactory.getLogger(AnnouncementPublishedPublisher.class);
    static final String EVENT_TYPE = "announcements.published";
    static final String CHANNEL = "announcements";

    private final RabbitTemplate rabbit;
    private final RabbitProperties props;
    private final ObjectMapper mapper;
    private final ThreadPoolTaskExecutor announcementEventExecutor;

    public AnnouncementPublishedPublisher(RabbitTemplate rabbit, RabbitProperties props, ObjectMapper mapper,
            @Qualifier("announcementEventExecutor") ThreadPoolTaskExecutor announcementEventExecutor) {
        this.rabbit = rabbit;
        this.props = props;
        this.mapper = mapper;
        this.announcementEventExecutor = announcementEventExecutor;
    }

    public void publishAfterCommit(UUID complexId, UUID announcementId, String title, List<UUID> residentUserIds) {
        if (residentUserIds == null || residentUserIds.isEmpty()) {
            return;
        }
        List<String> userIdStrings = residentUserIds.stream().map(UUID::toString).toList();
        Map<String, Object> payload = Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", EVENT_TYPE,
                "occurredAt", Instant.now().toString(),
                "conjuntoId", complexId.toString(),
                "audience", Map.of("type", "USER", "userIds", userIdStrings),
                "notification", Map.of(
                        "title", "Nuevo comunicado",
                        "body", title == null ? "" : title,
                        "channel", CHANNEL,
                        "priority", "NORMAL"),
                "data", Map.of(
                        "deepLink", "urbanguard://news",
                        "announcementId", announcementId.toString()));
        Runnable task = () -> {
            try {
                rabbit.convertAndSend(props.exchange(), EVENT_TYPE, write(payload));
            } catch (CancellationException ex) {
                log.warn("Publicación de anuncio cancelada eventType={} complexId={} announcementId={}",
                        EVENT_TYPE, complexId, announcementId, ex);
            } catch (RuntimeException ex) {
                Throwable cause = ex.getCause();
                if (cause instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    log.warn("Publicación de anuncio interrumpida eventType={} complexId={} announcementId={}",
                            EVENT_TYPE, complexId, announcementId, ex);
                    return;
                }
                log.error("No se pudo publicar evento de anuncio eventType={} complexId={} announcementId={}",
                        EVENT_TYPE, complexId, announcementId, ex);
            } catch (Exception ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    log.warn("Publicación de anuncio interrumpida eventType={} complexId={} announcementId={}",
                            EVENT_TYPE, complexId, announcementId, ex);
                    return;
                }
                log.error("No se pudo publicar evento de anuncio eventType={} complexId={} announcementId={}",
                        EVENT_TYPE, complexId, announcementId, ex);
            }
        };
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submitTask(complexId, announcementId, task);
                }
            });
        } else {
            submitTask(complexId, announcementId, task);
        }
    }

    private void submitTask(UUID complexId, UUID announcementId, Runnable task) {
        try {
            announcementEventExecutor.execute(task);
        } catch (RejectedExecutionException ex) {
            log.warn("No se pudo encolar evento de anuncio eventType={} complexId={} announcementId={}",
                    EVENT_TYPE, complexId, announcementId, ex);
        }
    }

    private String write(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo serializar el evento de anuncio", ex);
        }
    }
}
