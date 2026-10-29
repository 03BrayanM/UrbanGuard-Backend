package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.response.PatrolExecutionView;
import co.edu.unicauca.security_service.dto.response.PatrolPointView;
import co.edu.unicauca.security_service.entity.CheckpointScan;
import co.edu.unicauca.security_service.entity.OccurrenceCheckpoint;
import co.edu.unicauca.security_service.entity.PatrolExecution;
import co.edu.unicauca.security_service.entity.PatrolOccurrence;
import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import co.edu.unicauca.security_service.repository.PatrolGuardSnapshotRepository;
import co.edu.unicauca.security_service.repository.PatrolJdbcRepository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatrolExecutionStore {
    private final PatrolJdbcRepository db;
    private final PatrolOccurrenceStore occurrences;
    private final UidNormalizer uids;
    private final Clock clock;
    private final ObjectMapper json;
    private final PatrolEventOutboxJpaRepository outbox;
    private final PatrolGuardSnapshotService guardSnapshots;
    private final PatrolGuardSnapshotRepository guardSnapshotRepository;

    public PatrolExecutionStore(PatrolJdbcRepository db, PatrolOccurrenceStore occurrences,
            UidNormalizer uids, Clock clock, ObjectMapper json,
            Optional<PatrolEventOutboxJpaRepository> outbox,
            Optional<PatrolGuardSnapshotService> guardSnapshots,
            Optional<PatrolGuardSnapshotRepository> guardSnapshotRepository) {
        this.db = db;
        this.occurrences = occurrences;
        this.uids = uids;
        this.clock = clock;
        this.json = json;
        this.outbox = outbox == null ? null : outbox.orElse(null);
        this.guardSnapshots = guardSnapshots == null ? null : guardSnapshots.orElse(null);
        this.guardSnapshotRepository = guardSnapshotRepository == null ? null : guardSnapshotRepository.orElse(null);
    }

    @Transactional
    public PatrolExecutionView start(UUID complexId, UUID occurrenceId, UUID guardId) {
        var priorClaim = db.lockedClaim(guardId);
        PatrolOccurrence occurrence = db.occurrence(complexId, occurrenceId, true)
                .orElseThrow(PatrolExecutionStore::notFound);
        List<OccurrenceCheckpoint> points = db.points(occurrenceId);
        List<OccurrenceCheckpoint> sorted = points.stream()
                .sorted(Comparator.comparing(OccurrenceCheckpoint::checkpointId)).toList();
        List<Map<String, Object>> inactive = new ArrayList<>();
        for (OccurrenceCheckpoint point : sorted) {
            if (!db.lockCheckpoint(complexId, point.checkpointId()))
                inactive.add(Map.of("checkpointId", point.checkpointId(), "name", point.name(),
                        "position", point.position()));
        }
        Instant now = clock.instant();
        if (now.isBefore(occurrence.earliestStartAt())) {
            Map<String, Object> details = Map.of(
                    "serverTime", now,
                    "earliestStartAt", occurrence.earliestStartAt(),
                    "deadlineAt", occurrence.deadlineAt(),
                    "scheduledAt", occurrence.scheduledAt()
            );
            throw new PatrolApiException(HttpStatus.CONFLICT, "TOO_EARLY", "El recorrido aún no se puede iniciar", details);
        }
        if (!now.isBefore(occurrence.deadlineAt())) {
            Map<String, Object> details = Map.of(
                    "serverTime", now,
                    "earliestStartAt", occurrence.earliestStartAt(),
                    "deadlineAt", occurrence.deadlineAt(),
                    "scheduledAt", occurrence.scheduledAt()
            );
            throw new PatrolApiException(HttpStatus.CONFLICT, "OCCURRENCE_EXPIRED", "El recorrido ya venció", details);
        }
        if (db.byOccurrence(occurrenceId).isPresent())
            throw conflict("OCCURRENCE_ALREADY_STARTED", "El recorrido ya fue iniciado");
        boolean replaceClaim = priorClaim.isPresent();
        if (replaceClaim) {
            PatrolExecution previous = db.executionById(priorClaim.orElseThrow())
                    .orElseThrow(() -> new IllegalStateException("Reserva de GUARD inconsistente"));
            PatrolOccurrence previousOccurrence = db.occurrence(previous.complexId(), previous.occurrenceId(), false)
                    .orElseThrow(() -> new IllegalStateException("Occurrence de reserva inconsistente"));
            if (previous.completedAt() == null && now.isBefore(previousOccurrence.deadlineAt()))
                throw conflict("GUARD_ALREADY_HAS_ACTIVE_EXECUTION", "El vigilante ya tiene un recorrido en progreso");
        }
        if (!inactive.isEmpty())
            throw new PatrolApiException(HttpStatus.CONFLICT, "ROUTE_HAS_INACTIVE_CHECKPOINTS",
                    "No se puede iniciar el recorrido porque contiene puntos de control inactivos.", inactive);
        PatrolExecution execution = new PatrolExecution(UUID.randomUUID(), occurrenceId, complexId, guardId, now, null, null);
        try {
            db.insertExecution(execution);
            db.claim(guardId, execution.id(), replaceClaim);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getMostSpecificCause().getMessage() != null
                    && ex.getMostSpecificCause().getMessage().contains("guard_active_claims_pkey"))
                throw conflict("GUARD_ALREADY_HAS_ACTIVE_EXECUTION", "El vigilante ya tiene un recorrido en progreso");
            throw conflict("OCCURRENCE_ALREADY_STARTED", "El recorrido ya fue iniciado");
        }
        try {
            if (guardSnapshots != null) {
                guardSnapshots.ensureGuard(guardId, complexId);
            }
        } catch (Exception ex) {
            // No bloquear inicio de ronda por sincronización de guardia
        }
        return view(execution, occurrence, points, now);
    }

    @Transactional(readOnly = true)
    public PatrolExecutionView detail(UUID complexId, UUID executionId, UUID guardId) {
        PatrolExecution execution = owned(complexId, executionId, guardId, false);
        PatrolOccurrence occurrence = db.occurrence(complexId, execution.occurrenceId(), false).orElseThrow();
        return view(execution, occurrence, db.points(occurrence.id()), clock.instant());
    }

    @Transactional(readOnly = true)
    public PatrolExecutionView active(UUID complexId, UUID guardId) {
        return db.activeExecution(guardId, clock.instant())
                .filter(value -> value.complexId().equals(complexId))
                .map(value -> detail(complexId, value.id(), guardId)).orElse(null);
    }

    @Transactional(readOnly = true)
    public List<PatrolExecutionView> mine(UUID complexId, UUID guardId) {
        Instant now = clock.instant();
        return db.executionsForGuard(complexId, guardId, 20).stream()
                .map(execution -> {
                    PatrolOccurrence occurrence = db.occurrence(
                            complexId, execution.occurrenceId(), false
                    ).orElseThrow(() -> new IllegalStateException(
                            "La ejecución no tiene una ocurrencia asociada"
                    ));
                    return view(execution, occurrence, db.points(occurrence.id()), now);
                })
                .toList();
    }

    public record ScanResult(int status, String json) {}

    @Transactional
    public ScanResult scan(UUID complexId, UUID executionId, UUID guardId, String uidInput, String key) {
        if (key == null || key.isBlank() || key.length() > 120)
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "Clave de idempotencia inválida");
        String uid = uids.normalize(uidInput);
        // The claim is locked before the execution, matching start/completion lock order.
        db.lockedClaim(guardId);
        PatrolExecution execution = owned(complexId, executionId, guardId, true);
        var previous = db.attempt(executionId, key);
        if (previous.isPresent()) {
            if (!previous.orElseThrow().uid().equals(uid))
                throw conflict("IDEMPOTENCY_CONFLICT", "Clave de idempotencia reutilizada con otro UID");
            return new ScanResult(previous.orElseThrow().status(), previous.orElseThrow().responseJson());
        }
        PatrolOccurrence occurrence = db.occurrence(complexId, execution.occurrenceId(), false).orElseThrow();
        Instant now = clock.instant();
        if (execution.completedAt() != null)
            return rejected(executionId, key, uid, "EXECUTION_ALREADY_COMPLETED", "El recorrido ya terminó");
        if (!now.isBefore(occurrence.deadlineAt()))
            return rejected(executionId, key, uid, "EXECUTION_INCOMPLETE", "El recorrido ya venció");
        List<OccurrenceCheckpoint> points = db.points(occurrence.id());
        List<CheckpointScan> scans = db.scans(executionId);
        if (scans.size() >= points.size())
            return rejected(executionId, key, uid, "EXECUTION_ALREADY_COMPLETED", "El recorrido ya terminó");
        OccurrenceCheckpoint expected = points.get(scans.size());
        var tag = db.activeTag(uid);
        if (tag.isEmpty() || !tag.orElseThrow().complexId().equals(complexId))
            return rejected(executionId, key, uid, "UNKNOWN_NFC_TAG", "Tag NFC no encontrado", HttpStatus.NOT_FOUND);
        UUID scannedCheckpoint = tag.orElseThrow().checkpointId();
        db.lockCheckpoint(complexId, scannedCheckpoint);
        tag = db.activeTag(uid);
        if (tag.isEmpty() || !tag.orElseThrow().checkpointId().equals(scannedCheckpoint))
            return rejected(executionId, key, uid, "UNKNOWN_NFC_TAG", "Tag NFC no encontrado", HttpStatus.NOT_FOUND);
        now = clock.instant();
        if (!now.isBefore(occurrence.deadlineAt()))
            return rejected(executionId, key, uid, "EXECUTION_INCOMPLETE", "El recorrido ya venció");
        if (!expected.checkpointId().equals(scannedCheckpoint)) {
            boolean inRoute = points.stream().anyMatch(p -> p.checkpointId().equals(scannedCheckpoint));
            if (!inRoute) return rejected(executionId, key, uid, "UNKNOWN_NFC_TAG", "Tag NFC no encontrado", HttpStatus.NOT_FOUND);
            Map<String, Object> details = Map.of("expectedCheckpoint",
                    Map.of("checkpointId", expected.checkpointId(), "name", expected.name(),
                            "position", expected.position()));
            return rejected(executionId, key, uid, "CHECKPOINT_OUT_OF_ORDER",
                    "El punto escaneado no es el siguiente punto esperado.", HttpStatus.CONFLICT, details);
        }
        UUID scanId = UUID.randomUUID();
        db.insertScan(scanId, execution, expected, now, tag.orElseThrow().assignmentId());
        boolean last = scans.size() + 1 == points.size();
        if (last) {
            db.complete(executionId, now, "COMPLETED");
            db.releaseClaim(guardId, executionId);
            execution = new PatrolExecution(execution.id(), execution.occurrenceId(), complexId,
                    guardId, execution.startedAt(), now, "COMPLETED");
        }
        String body = serialize(view(execution, occurrence, points, now));
        db.insertAttempt(executionId, key, uid, 200, body, scanId);
        return new ScanResult(200, body);
    }

    @Transactional
    public PatrolExecutionView finish(UUID complexId, UUID executionId, UUID guardId) {
        // Lock claim and execution for safe concurrent close
        db.lockedClaim(guardId);
        PatrolExecution execution = owned(complexId, executionId, guardId, true);
        PatrolOccurrence occurrence = db.occurrence(complexId, execution.occurrenceId(), false)
                .orElseThrow(PatrolExecutionStore::notFound);
        Instant now = clock.instant();

        // Idempotency: if already completed, return existing view
        if (execution.completedAt() != null) {
            return view(execution, occurrence, db.points(occurrence.id()), now);
        }

        // Validate expiration
        if (!now.isBefore(occurrence.deadlineAt())) {
            throw conflict("OCCURRENCE_EXPIRED", "El recorrido ya venció");
        }

        List<OccurrenceCheckpoint> points = db.points(occurrence.id());
        List<CheckpointScan> scans = db.scans(executionId);

        String reason = (scans.size() >= points.size()) ? "COMPLETED" : "POINTS_MISSING";
        db.complete(executionId, now, reason);
        db.releaseClaim(guardId, executionId);

        if ("POINTS_MISSING".equals(reason)) {
            try {
                publishIncomplete(occurrence, execution, reason, now);
            } catch (Exception ex) {
                // No bloquear el cierre por fallo de publicación
            }
        }

        PatrolExecution completedExecution = new PatrolExecution(execution.id(), execution.occurrenceId(),
                complexId, guardId, execution.startedAt(), now, reason);
        return view(completedExecution, occurrence, points, now);
    }

    private ScanResult rejected(UUID executionId, String key, String uid, String code, String message) {
        return rejected(executionId, key, uid, code, message, HttpStatus.CONFLICT);
    }
    private ScanResult rejected(UUID executionId, String key, String uid, String code, String message, HttpStatus status) {
        return rejected(executionId, key, uid, code, message, status, null);
    }
    private ScanResult rejected(UUID executionId, String key, String uid, String code,
            String message, HttpStatus status, Object details) {
        Map<String, Object> body = new HashMap<>();
        body.put("code", code);
        body.put("message", message);
        if (details != null) body.put("details", details);
        String content = serialize(body);
        db.insertAttempt(executionId, key, uid, status.value(), content, null);
        return new ScanResult(status.value(), content);
    }

    private PatrolExecution owned(UUID complexId, UUID executionId, UUID guardId, boolean lock) {
        PatrolExecution execution = db.execution(complexId, executionId, lock).orElseThrow(PatrolExecutionStore::notFound);
        if (!execution.guardId().equals(guardId)) throw notFound();
        return execution;
    }

    private PatrolExecutionView view(PatrolExecution execution, PatrolOccurrence occurrence,
            List<OccurrenceCheckpoint> points, Instant now) {
        Map<UUID, Instant> accepted = new HashMap<>();
        for (CheckpointScan scan : db.scans(execution.id()))
            accepted.put(scan.checkpointId(), scan.scannedAt());
        List<PatrolPointView> views = points.stream()
                .map(point -> new PatrolPointView(point.checkpointId(), point.position(), point.name(),
                        accepted.get(point.checkpointId()))).toList();
        PatrolPointView next = views.stream().filter(point -> point.scannedAt() == null).findFirst().orElse(null);
        String status = occurrences.view(occurrence, execution, now, execution.guardId()).status();
        return new PatrolExecutionView(execution.id(), occurrence.id(), occurrence.routeId(),
                occurrence.routeName(), occurrence.scheduledAt(), occurrence.earliestStartAt(),
                occurrence.deadlineAt(), execution.startedAt(), execution.completedAt(),
                execution.completionReason(), status, now,
                accepted.size(), views.size(), next, views);
    }

    private void publishIncomplete(PatrolOccurrence occurrence, PatrolExecution execution, String reason,
            Instant now) {
        if (outbox == null) {
            return;
        }
        UUID eventId = UUID.nameUUIDFromBytes(("patrol-incomplete:" + execution.id() + ":" + reason)
                .getBytes(StandardCharsets.UTF_8));
        String deepLink = "urbanguard://patrol/inbox?occurrenceId=" + occurrence.id();
        List<OccurrenceCheckpoint> points = db.points(occurrence.id());
        List<CheckpointScan> scans = db.scans(execution.id());
        String guardFullName = null;
        if (guardSnapshotRepository != null && execution.guardId() != null) {
            guardFullName = guardSnapshotRepository.findById(execution.guardId()).map(s -> s.fullName).orElse(null);
        }
        if (guardFullName != null && guardFullName.matches("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")) {
            guardFullName = "Vigilante";
        }
        if (guardFullName == null || guardFullName.isBlank()) {
            guardFullName = "Vigilante";
        }
        Map<String, Object> data = new HashMap<>();
        data.put("occurrenceId", occurrence.id().toString());
        data.put("executionId", execution.id().toString());
        data.put("routeId", occurrence.routeId().toString());
        data.put("routeName", occurrence.routeName());
        data.put("guardId", execution.guardId().toString());
        data.put("guardFullName", guardFullName);
        data.put("scannedCount", String.valueOf(scans.size()));
        data.put("expectedCount", String.valueOf(points.size()));
        data.put("complexId", occurrence.complexId().toString());
        data.put("scheduledAt", occurrence.scheduledAt().toString());
        data.put("deadlineAt", occurrence.deadlineAt().toString());
        data.put("reason", reason);
        data.put("deepLink", deepLink);
        String title = "Ronda incompleta - " + occurrence.routeName();
        String body = guardFullName + " no completó todos los puntos (" + scans.size() + "/" + points.size() + ").";
        Map<String, Object> event = new HashMap<>();
        event.put("eventId", eventId.toString());
        event.put("eventType", "security.patrol.non_compliant");
        event.put("occurredAt", now.toString());
        event.put("conjuntoId", occurrence.complexId().toString());
        event.put("audience", Map.of("type", "ROLE", "userIds", List.of(), "role", "ADMIN"));
        event.put("notification", Map.of("title", title, "body", body, "channel", "patrol", "priority", "HIGH"));
        event.put("data", data);
        String payload = serialize(event);
        outbox.save(new co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity(eventId,
                "security.patrol.non_compliant", payload, now));
    }

    private String serialize(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JacksonException ex) { throw new IllegalStateException("No se pudo serializar resultado", ex); }
    }
    private static PatrolApiException notFound() {
        return new PatrolApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Recurso no encontrado");
    }
    private static PatrolApiException conflict(String code, String message) {
        return new PatrolApiException(HttpStatus.CONFLICT, code, message);
    }
}
