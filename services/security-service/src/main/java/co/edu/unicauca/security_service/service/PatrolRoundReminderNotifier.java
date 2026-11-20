package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.entity.PatrolComplianceNotificationEntity;
import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import co.edu.unicauca.security_service.repository.PatrolComplianceNotificationRepository;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Envía recordatorios flotantes de rondas NFC a los vigilantes del conjunto:
 * - {@code ROUND_DUE}: al abrirse la ventana horaria de una ronda programada.
 * - {@code ROUND_EXPIRING}: cuando faltan 10 minutos o menos para el límite
 *   y aún quedan puntos NFC pendientes por escanear.
 */
@Service
public class PatrolRoundReminderNotifier {

    static final String TYPE_ROUND_DUE = "ROUND_DUE";
    static final String TYPE_ROUND_EXPIRING = "ROUND_EXPIRING";
    static final String EVENT_ROUND_DUE = "security.patrol.round_due";
    static final String EVENT_ROUND_EXPIRING = "security.patrol.round_expiring";
    private static final Duration EXPIRING_WINDOW = Duration.ofMinutes(10);
    private static final Logger log = LoggerFactory.getLogger(PatrolRoundReminderNotifier.class);

    private final JdbcTemplate db;
    private final PatrolComplianceNotificationRepository notifications;
    private final PatrolEventOutboxJpaRepository outbox;
    private final Clock clock;
    private final ObjectMapper json;

    public PatrolRoundReminderNotifier(JdbcTemplate db, PatrolComplianceNotificationRepository notifications,
            PatrolEventOutboxJpaRepository outbox, Clock clock, ObjectMapper json) {
        this.db = db;
        this.notifications = notifications;
        this.outbox = outbox;
        this.clock = clock;
        this.json = json;
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 30000)
    @Transactional
    public void notifyActiveRounds() {
        Instant now = clock.instant();
        if (now == null) {
            return;
        }
        List<ActiveRoundRow> active = db.query("""
                SELECT o.id AS occurrence_id, o.complex_id, o.route_id, o.route_name_snapshot AS route_name,
                       o.scheduled_at, o.deadline_at,
                       e.id AS execution_id,
                       (SELECT COUNT(*) FROM occurrence_checkpoints oc WHERE oc.occurrence_id = o.id) AS expected_count,
                       (SELECT COUNT(*) FROM checkpoint_scans cs WHERE cs.execution_id = e.id) AS scanned_count
                FROM patrol_occurrences o
                LEFT JOIN patrol_executions e ON e.occurrence_id = o.id
                WHERE o.scheduled_at <= ?
                  AND o.deadline_at > ?
                  AND e.completed_at IS NULL
                """, (rs, row) -> new ActiveRoundRow(
                UUID.fromString(rs.getString("occurrence_id")),
                UUID.fromString(rs.getString("complex_id")),
                UUID.fromString(rs.getString("route_id")),
                rs.getString("route_name"),
                rs.getTimestamp("scheduled_at").toInstant(),
                rs.getTimestamp("deadline_at").toInstant(),
                rs.getString("execution_id") == null ? null : UUID.fromString(rs.getString("execution_id")),
                rs.getObject("scanned_count") == null ? 0 : ((Number) rs.getObject("scanned_count")).intValue(),
                rs.getObject("expected_count") == null ? 0 : ((Number) rs.getObject("expected_count")).intValue()),
                Timestamp.from(now), Timestamp.from(now));

        Instant expiringThreshold = now.plus(EXPIRING_WINDOW);
        for (ActiveRoundRow row : active) {
            notifyIfNotSent(row, TYPE_ROUND_DUE, now);
            boolean hasPendingPoints = row.expectedCount() > 0 && row.scannedCount() < row.expectedCount();
            boolean isExpiringSoon = !row.deadlineAt().isAfter(expiringThreshold);
            if (hasPendingPoints && isExpiringSoon) {
                notifyIfNotSent(row, TYPE_ROUND_EXPIRING, now);
            }
        }
    }

    private void notifyIfNotSent(ActiveRoundRow row, String type, Instant now) {
        if (notifications.existsByComplexIdAndOccurrenceIdAndType(row.complexId(), row.occurrenceId(), type)) {
            return;
        }
        try {
            publish(row, type, now);
            notifications.save(new PatrolComplianceNotificationEntity(
                    UUID.randomUUID(), row.complexId(), row.occurrenceId(), row.executionId(), type, now));
        } catch (Exception ex) {
            log.warn("No se pudo notificar recordatorio de ronda occurrenceId={} type={}",
                    row.occurrenceId(), type, ex);
        }
    }

    private void publish(ActiveRoundRow row, String type, Instant now) throws Exception {
        boolean expiring = TYPE_ROUND_EXPIRING.equals(type);
        String eventType = expiring ? EVENT_ROUND_EXPIRING : EVENT_ROUND_DUE;
        UUID eventId = UUID.nameUUIDFromBytes(("patrol-reminder:" + row.occurrenceId() + ":" + type)
                .getBytes(StandardCharsets.UTF_8));
        String title = expiring
                ? "Ronda por vencer - " + row.routeName()
                : "Ronda disponible - " + row.routeName();
        String body = expiring
                ? "Quedan menos de 10 minutos para completar " + row.routeName()
                        + " (" + row.scannedCount() + "/" + row.expectedCount() + " puntos NFC)."
                : "Ya puedes iniciar la ronda " + row.routeName()
                        + " (" + row.expectedCount() + " puntos NFC).";

        Map<String, String> data = new LinkedHashMap<>();
        data.put("occurrenceId", row.occurrenceId().toString());
        data.put("routeId", row.routeId().toString());
        data.put("routeName", row.routeName());
        data.put("complexId", row.complexId().toString());
        data.put("scheduledAt", row.scheduledAt().toString());
        data.put("deadlineAt", row.deadlineAt().toString());
        data.put("scannedCount", String.valueOf(row.scannedCount()));
        data.put("expectedCount", String.valueOf(row.expectedCount()));
        data.put("reason", type);
        data.put("deepLink", "urbanguard://patrol/guard");

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", eventId.toString());
        event.put("eventType", eventType);
        event.put("occurredAt", now.toString());
        event.put("conjuntoId", row.complexId().toString());
        event.put("audience", Map.of("type", "ROLE", "userIds", List.of(), "role", "GUARD"));
        event.put("notification", Map.of("title", title, "body", body, "channel", "patrol", "priority", "HIGH"));
        event.put("data", data);

        outbox.save(new PatrolEventOutboxEntity(eventId, eventType, json.writeValueAsString(event), now));
    }

    record ActiveRoundRow(UUID occurrenceId, UUID complexId, UUID routeId, String routeName,
            Instant scheduledAt, Instant deadlineAt, UUID executionId, int scannedCount, int expectedCount) {
    }
}
