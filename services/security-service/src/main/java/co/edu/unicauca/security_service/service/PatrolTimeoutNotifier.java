package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.entity.PatrolComplianceNotificationEntity;
import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import co.edu.unicauca.security_service.repository.PatrolComplianceNotificationRepository;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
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

@Service
public class PatrolTimeoutNotifier {
    private static final Logger log = LoggerFactory.getLogger(PatrolTimeoutNotifier.class);
    private final JdbcTemplate db;
    private final PatrolComplianceNotificationRepository notifications;
    private final PatrolEventOutboxJpaRepository outbox;
    private final Clock clock;
    private final ObjectMapper json;

    public PatrolTimeoutNotifier(JdbcTemplate db, PatrolComplianceNotificationRepository notifications,
            PatrolEventOutboxJpaRepository outbox, Clock clock, ObjectMapper json) {
        this.db = db;
        this.notifications = notifications;
        this.outbox = outbox;
        this.clock = clock;
        this.json = json;
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    @Transactional
    public void notifyTimedOut() {
        Instant now = clock.instant();
        if (now == null) {
            return;
        }
        List<TimeoutRow> timedOut = db.query("""
                SELECT o.id AS occurrence_id, o.complex_id, o.route_id, o.route_name_snapshot AS route_name,
                       o.scheduled_at, o.deadline_at,
                       e.id AS execution_id, e.guard_id,
                       g.full_name AS guard_full_name,
                       (SELECT COUNT(*) FROM occurrence_checkpoints oc WHERE oc.occurrence_id = o.id) AS expected_count,
                       (SELECT COUNT(*) FROM checkpoint_scans cs WHERE cs.execution_id = e.id) AS scanned_count
                FROM patrol_occurrences o
                LEFT JOIN patrol_executions e ON e.occurrence_id = o.id
                LEFT JOIN patrol_guards_snapshot g ON g.guard_id = e.guard_id
                WHERE o.deadline_at < ?
                  AND (e.completed_at IS NULL OR e.id IS NULL)
                """, (rs, row) -> new TimeoutRow(
                UUID.fromString(rs.getString("occurrence_id")),
                UUID.fromString(rs.getString("complex_id")),
                UUID.fromString(rs.getString("route_id")),
                rs.getString("route_name"),
                rs.getTimestamp("scheduled_at").toInstant(),
                rs.getTimestamp("deadline_at").toInstant(),
                rs.getString("execution_id") == null ? null : UUID.fromString(rs.getString("execution_id")),
                rs.getString("guard_id") == null ? null : UUID.fromString(rs.getString("guard_id")),
                rs.getString("guard_full_name"),
                rs.getObject("scanned_count") == null ? 0 : ((Number) rs.getObject("scanned_count")).intValue(),
                rs.getObject("expected_count") == null ? 0 : ((Number) rs.getObject("expected_count")).intValue(),
                rs.getString("execution_id") != null), Timestamp.from(now));

        for (TimeoutRow row : timedOut) {
            String type = row.hasExecution() ? "TIMEOUT" : "NOT_PERFORMED";
            if (notifications.existsByComplexIdAndOccurrenceIdAndType(row.complexId(), row.occurrenceId(), type)) {
                continue;
            }
            try {
                publish(row, type, now);
                notifications.save(new PatrolComplianceNotificationEntity(UUID.randomUUID(), row.complexId(),
                        row.occurrenceId(), row.executionId(), type, now));
            } catch (Exception ex) {
                log.warn("No se pudo notificar ronda vencida occurrenceId={}", row.occurrenceId(), ex);
            }
        }
    }

    private void publish(TimeoutRow row, String type, Instant now) throws Exception {
        UUID eventId = UUID.nameUUIDFromBytes(("patrol-timeout:" + row.occurrenceId() + ":" + type)
                .getBytes(StandardCharsets.UTF_8));
        String deepLink = "urbanguard://patrol/inbox?occurrenceId=" + row.occurrenceId();
        Map<String, Object> data = new HashMap<>();
        data.put("occurrenceId", row.occurrenceId().toString());
        if (row.executionId() != null) {
            data.put("executionId", row.executionId().toString());
        }
        data.put("routeId", row.routeId().toString());
        data.put("routeName", row.routeName());
        if (row.guardId() != null) {
            data.put("guardId", row.guardId().toString());
        }
        String guardFullName = row.guardFullName();
        if (guardFullName != null && guardFullName.matches("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")) {
            guardFullName = "Vigilante";
        }
        if (row.hasExecution()) {
            if (guardFullName == null || guardFullName.isBlank()) {
                guardFullName = "Vigilante";
            }
            data.put("guardFullName", guardFullName);
            data.put("scannedCount", String.valueOf(row.scannedCount()));
            data.put("expectedCount", String.valueOf(row.expectedCount()));
        }
        data.put("complexId", row.complexId().toString());
        data.put("scheduledAt", row.scheduledAt().toString());
        data.put("deadlineAt", row.deadlineAt().toString());
        data.put("reason", type);
        data.put("deepLink", deepLink);
        String title = row.hasExecution() ? "Ronda vencida sin completar - " + row.routeName()
                : "Ronda no realizada - " + row.routeName();
        String body;
        if (row.hasExecution()) {
            body = guardFullName + " inició la ronda pero no la completó antes del vencimiento (" + row.scannedCount()
                    + "/" + row.expectedCount() + ").";
        } else {
            body = "La ronda " + row.routeName() + " no fue iniciada dentro de la ventana programada.";
        }
        Map<String, Object> event = new HashMap<>();
        event.put("eventId", eventId.toString());
        event.put("eventType", "security.patrol.non_compliant");
        event.put("occurredAt", now.toString());
        event.put("conjuntoId", row.complexId().toString());
        event.put("audience", Map.of("type", "ROLE", "userIds", List.of(), "role", "ADMIN"));
        event.put("notification", Map.of("title", title, "body", body, "channel", "patrol", "priority", "HIGH"));
        event.put("data", data);
        String payload = json.writeValueAsString(event);
        outbox.save(new PatrolEventOutboxEntity(eventId, "security.patrol.non_compliant", payload, now));
    }

    private record TimeoutRow(UUID occurrenceId, UUID complexId, UUID routeId, String routeName,
            Instant scheduledAt, Instant deadlineAt, UUID executionId, UUID guardId, String guardFullName,
            int scannedCount, int expectedCount, boolean hasExecution) {
    }
}
