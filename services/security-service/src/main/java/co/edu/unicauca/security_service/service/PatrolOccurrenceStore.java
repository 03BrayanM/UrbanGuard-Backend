package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.request.CreatePatrolBatchRequest;
import co.edu.unicauca.security_service.dto.response.PatrolOccurrenceView;
import co.edu.unicauca.security_service.entity.Checkpoint;
import co.edu.unicauca.security_service.entity.PatrolExecution;
import co.edu.unicauca.security_service.entity.PatrolOccurrence;
import co.edu.unicauca.security_service.entity.RouteCheckpoint;
import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.repository.PatrolJdbcRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.repository.RouteCheckpointRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.DayOfWeek;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatrolOccurrenceStore {
    public static final ZoneId ZONE = ZoneId.of("America/Bogota");
    private final PatrolJdbcRepository db;
    private final PatrolRouteRepository routes;
    private final RouteCheckpointRepository links;
    private final CheckpointRepository checkpoints;
    private final Clock clock;

    public PatrolOccurrenceStore(PatrolJdbcRepository db, PatrolRouteRepository routes,
            RouteCheckpointRepository links, CheckpointRepository checkpoints, Clock clock) {
        this.db = db;
        this.routes = routes;
        this.links = links;
        this.checkpoints = checkpoints;
        this.clock = clock;
    }

    @Transactional
    public List<PatrolOccurrenceView> create(UUID complexId, UUID actor, CreatePatrolBatchRequest request) {
        LocalDate week = request.getWeekStartDate();
        if (!DayOfWeek.MONDAY.equals(week.getDayOfWeek())) throw bad();
        db.lockCalendar(complexId);
        Instant now = clock.instant();
        List<PatrolOccurrence> existing = db.allForUpdate(complexId);
        List<PatrolOccurrence> added = new ArrayList<>();
        Map<UUID, List<Checkpoint>> snapshots = new HashMap<>();
        for (CreatePatrolBatchRequest.Entry entry : request.getOccurrences()) {
            if (entry.getScheduledAt() == null || entry.getRouteId() == null) throw bad();
            OffsetDateTime requestedAt;
            try { requestedAt = OffsetDateTime.parse(entry.getScheduledAt()); }
            catch (DateTimeParseException ex) { throw bad(); }
            Instant scheduled = requestedAt.toInstant();
            var local = scheduled.atZone(ZONE);
            if (!local.getOffset().equals(requestedAt.getOffset())
                    || local.toLocalDate().isBefore(week)
                    || !local.toLocalDate().isBefore(week.plusDays(7))) throw bad();
            var route = routes.findByIdAndComplexId(entry.getRouteId(), complexId)
                    .orElseThrow(() -> new PatrolApiException(HttpStatus.NOT_FOUND, "ROUTE_NOT_FOUND", "Recorrido no encontrado"));
            List<RouteCheckpoint> parts = links.findByRouteIdOrderByPositionAsc(route.id);
            if (parts.isEmpty()) throw new PatrolApiException(HttpStatus.CONFLICT, "ROUTE_EMPTY", "Recorrido sin puntos");
            List<Checkpoint> points = new ArrayList<>();
            for (RouteCheckpoint part : parts) {
                Checkpoint checkpoint = checkpoints.findLockedByIdAndComplexId(part.checkpointId, complexId)
                        .orElseThrow(() -> new PatrolApiException(HttpStatus.NOT_FOUND, "CHECKPOINT_NOT_FOUND", "Punto no encontrado"));
                points.add(checkpoint);
            }
            UUID id = UUID.randomUUID();
            added.add(new PatrolOccurrence(id, complexId, route.id, route.name,
                    scheduled, scheduled.minus(10, ChronoUnit.MINUTES), scheduled.plus(3, ChronoUnit.HOURS), now, actor));
            snapshots.put(id, points);
        }
        List<PatrolOccurrence> combined = new ArrayList<>(existing);
        combined.addAll(added);
        combined.sort(Comparator.comparing(PatrolOccurrence::scheduledAt).thenComparing(PatrolOccurrence::id));
        Map<UUID, Instant> deadlines = new HashMap<>();
        for (int i = 0; i < combined.size(); i++) {
            PatrolOccurrence current = combined.get(i);
            Instant next = null;
            for (int j = i + 1; j < combined.size(); j++) {
                if (combined.get(j).scheduledAt().isAfter(current.scheduledAt())) {
                    next = combined.get(j).scheduledAt();
                    break;
                }
            }
            deadlines.put(current.id(), next == null ? current.scheduledAt().plus(3, ChronoUnit.HOURS) : next);
        }
        Instant freezeNow = clock.instant();
        for (PatrolOccurrence old : existing) {
            Instant deadline = deadlines.get(old.id());
            if (!deadline.equals(old.deadlineAt()) && !freezeNow.isBefore(old.earliestStartAt()))
                throw new PatrolApiException(HttpStatus.CONFLICT, "SCHEDULE_CONFLICT",
                        "La programación modificaría un recorrido con ventana ya abierta");
            if (!deadline.equals(old.deadlineAt())) db.deadline(old.id(), deadline);
        }
        List<PatrolOccurrenceView> result = new ArrayList<>();
        for (PatrolOccurrence candidate : added) {
            PatrolOccurrence value = candidate.withDeadline(deadlines.get(candidate.id()));
            db.insert(value);
            List<Checkpoint> points = snapshots.get(candidate.id());
            for (int position = 0; position < points.size(); position++)
                db.insertPoint(value.id(), complexId, points.get(position).id, position + 1, points.get(position).name);
            result.add(view(value, null, now, null));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<PatrolOccurrenceView> list(UUID complexId, LocalDate from, LocalDate to, UUID guard) {
        if (from == null || to == null || to.isBefore(from) || Duration.between(
                from.atStartOfDay(ZONE), to.plusDays(1).atStartOfDay(ZONE)).toDays() > 31) throw bad();
        Instant begin = from.atStartOfDay(ZONE).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(ZONE).toInstant();
        Instant now = clock.instant();
        return db.range(complexId, begin, end).stream()
                .map(item -> view(item, db.byOccurrence(item.id()).orElse(null), now, guard)).toList();
    }

    public PatrolOccurrenceView view(PatrolOccurrence occurrence, PatrolExecution execution,
            Instant now, UUID guard) {
        String status = effectiveStatus(occurrence, execution, now);
        boolean available = execution == null && !now.isBefore(occurrence.earliestStartAt())
                && now.isBefore(occurrence.deadlineAt());
        UUID visibleExecution = execution != null && (guard == null || guard.equals(execution.guardId()))
                ? execution.id() : null;
        return new PatrolOccurrenceView(occurrence.id(), occurrence.routeId(), occurrence.routeName(),
                occurrence.scheduledAt(), occurrence.earliestStartAt(), occurrence.deadlineAt(),
                db.points(occurrence.id()).size(), status, available, visibleExecution, now);
    }

    public static String effectiveStatus(PatrolOccurrence occurrence, PatrolExecution execution, Instant now) {
        if (execution != null) {
            if (execution.completedAt() != null) {
                if ("POINTS_MISSING".equals(execution.completionReason())) {
                    return "INCOMPLETE";
                }
                return "COMPLETED";
            }
            if (!now.isBefore(occurrence.deadlineAt())) {
                return "INCOMPLETE";
            }
            return "IN_PROGRESS";
        }
        if (!now.isBefore(occurrence.deadlineAt())) {
            return "NOT_PERFORMED";
        }
        return "SCHEDULED";
    }

    private static PatrolApiException bad() {
        return new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_SCHEDULE", "Programación inválida");
    }
}
