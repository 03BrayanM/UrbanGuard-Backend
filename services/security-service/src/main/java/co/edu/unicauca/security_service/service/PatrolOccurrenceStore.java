package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.request.CreatePatrolBatchRequest;
import co.edu.unicauca.security_service.dto.response.PatrolOccurrenceView;
import co.edu.unicauca.security_service.entity.Checkpoint;
import co.edu.unicauca.security_service.entity.PatrolExecution;
import co.edu.unicauca.security_service.entity.PatrolOccurrence;
import co.edu.unicauca.security_service.entity.PatrolRoute;
import co.edu.unicauca.security_service.entity.PatrolRouteSchedule;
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
import java.time.format.DateTimeFormatter;
import java.time.DayOfWeek;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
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
    private static final DateTimeFormatter EDIT_LOCK_TIME =
            DateTimeFormatter.ofPattern("EEEE d 'de' MMMM, HH:mm", java.util.Locale.forLanguageTag("es-CO"));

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
        return create(complexId, actor, request, false);
    }

    private List<PatrolOccurrenceView> create(UUID complexId, UUID actor, CreatePatrolBatchRequest request,
            boolean preserveOpenWindows) {
        LocalDate week = request.getWeekStartDate();
        if (!DayOfWeek.MONDAY.equals(week.getDayOfWeek())) throw bad();
        db.lockCalendar(complexId);
        Instant now = clock.instant();
        List<PatrolOccurrence> existing = db.allForUpdate(complexId);
        List<PatrolOccurrence> added = new ArrayList<>();
        Map<UUID, List<Checkpoint>> snapshots = new HashMap<>();
        Set<String> requestedSchedules = new HashSet<>();
        Set<UUID> requestedRoutes = new HashSet<>();
        if (request.getRouteIds() != null) {
            for (UUID routeId : request.getRouteIds()) {
                var route = routes.findByIdAndComplexId(routeId, complexId)
                        .orElseThrow(() -> new PatrolApiException(
                                HttpStatus.NOT_FOUND, "ROUTE_NOT_FOUND", "Recorrido no encontrado"));
                if (!route.active) {
                    throw new PatrolApiException(HttpStatus.CONFLICT, "ROUTE_INACTIVE", "El recorrido está inactivo");
                }
                requestedRoutes.add(routeId);
            }
        }
        if ((request.getOccurrences() == null || request.getOccurrences().isEmpty())
                && requestedRoutes.isEmpty()) throw bad();
        List<CreatePatrolBatchRequest.Entry> entries = request.getOccurrences() == null
                ? List.of() : request.getOccurrences();
        for (CreatePatrolBatchRequest.Entry entry : entries) {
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
            if (!route.active) {
                throw new PatrolApiException(HttpStatus.CONFLICT, "ROUTE_INACTIVE", "El recorrido está inactivo");
            }
            String scheduleKey = route.id + ":" + scheduled;
            if (!requestedSchedules.add(scheduleKey)) throw bad();
            requestedRoutes.add(route.id);
            PatrolOccurrence sameSchedule = existing.stream()
                    .filter(item -> item.routeId().equals(route.id) && item.scheduledAt().equals(scheduled))
                    .findFirst().orElse(null);
            if (sameSchedule != null) {
                if (now.isBefore(sameSchedule.earliestStartAt())
                        && db.byOccurrence(sameSchedule.id()).isEmpty()) {
                    List<Checkpoint> points = routePoints(complexId, route);
                    db.updateOccurrenceRouteName(sameSchedule.id(), route.name);
                    db.deleteOccurrencePoints(sameSchedule.id());
                    insertOccurrencePoints(sameSchedule.id(), complexId, points);
                }
                continue;
            }
            List<Checkpoint> points = routePoints(complexId, route);
            UUID id = UUID.randomUUID();
            added.add(new PatrolOccurrence(id, complexId, route.id, route.name,
                    scheduled, scheduled.minus(10, ChronoUnit.MINUTES), scheduled.plus(3, ChronoUnit.HOURS), now, actor));
            snapshots.put(id, points);
        }
        Set<UUID> removedIds = new HashSet<>();
        Instant freezeNow = clock.instant();
        for (PatrolOccurrence old : existing) {
            LocalDate occurrenceWeek = old.scheduledAt().atZone(ZONE)
                    .toLocalDate().with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            if (!requestedRoutes.contains(old.routeId())
                    || !occurrenceWeek.equals(week)
                    || requestedSchedules.contains(old.routeId() + ":" + old.scheduledAt())
                    || !freezeNow.isBefore(old.earliestStartAt())
                    || db.byOccurrence(old.id()).isPresent()) {
                continue;
            }
            db.deleteOccurrence(old.id());
            removedIds.add(old.id());
        }
        List<PatrolOccurrence> combined = new ArrayList<>(existing);
        combined.removeIf(item -> removedIds.contains(item.id()));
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
        for (PatrolOccurrence old : existing) {
            if (removedIds.contains(old.id())) continue;
            Instant deadline = deadlines.get(old.id());
            if (!deadline.equals(old.deadlineAt()) && !freezeNow.isBefore(old.earliestStartAt())) {
                if (preserveOpenWindows) {
                    deadlines.put(old.id(), old.deadlineAt());
                    continue;
                }
                throw new PatrolApiException(HttpStatus.CONFLICT, "SCHEDULE_CONFLICT",
                        "La programación modificaría un recorrido con ventana ya abierta");
            }
            if (!deadline.equals(old.deadlineAt())) db.deadline(old.id(), deadline);
        }
        List<PatrolOccurrenceView> result = new ArrayList<>();
        for (PatrolOccurrence candidate : added) {
            PatrolOccurrence value = candidate.withDeadline(deadlines.get(candidate.id()));
            db.insert(value);
            List<Checkpoint> points = snapshots.get(candidate.id());
            insertOccurrencePoints(value.id(), complexId, points);
            result.add(view(value, null, now, null));
        }
        return result;
    }

    @Transactional
    public void lockAndValidateRouteEditable(UUID complexId, UUID routeId) {
        lockAndValidateRouteChange(complexId, routeId, "editar");
    }

    @Transactional
    public void lockAndValidateRouteDeletable(UUID complexId, UUID routeId) {
        lockAndValidateRouteChange(complexId, routeId, "eliminar");
    }

    private void lockAndValidateRouteChange(UUID complexId, UUID routeId, String action) {
        db.lockCalendar(complexId);
        Instant now = clock.instant();
        for (PatrolOccurrence occurrence : db.allForUpdate(complexId)) {
            if (!occurrence.routeId().equals(routeId)) continue;

            PatrolExecution execution = db.byOccurrence(occurrence.id()).orElse(null);
            boolean occurrenceOpen = !now.isBefore(occurrence.earliestStartAt())
                    && now.isBefore(occurrence.deadlineAt());
            boolean executionInProgress = execution != null && execution.completedAt() == null
                    && now.isBefore(occurrence.deadlineAt());
            if (!executionInProgress && (!occurrenceOpen || execution != null)) continue;

            String scheduledAt = occurrence.scheduledAt().atZone(ZONE).format(EDIT_LOCK_TIME);
            String deadlineAt = occurrence.deadlineAt().atZone(ZONE).format(EDIT_LOCK_TIME);
            String message = "No se puede " + action + " esta ronda porque la ocurrencia del "
                    + scheduledAt + " ya está disponible o en curso. Inténtalo después de las "
                    + deadlineAt + ", cuando termine o venza.";
            throw new PatrolApiException(HttpStatus.CONFLICT, "ROUTE_HAS_OPEN_OCCURRENCE", message,
                    Map.of("occurrenceId", occurrence.id(), "scheduledAt", occurrence.scheduledAt(),
                            "earliestStartAt", occurrence.earliestStartAt(),
                            "deadlineAt", occurrence.deadlineAt()));
        }
    }

    private List<Checkpoint> routePoints(UUID complexId, PatrolRoute route) {
        List<RouteCheckpoint> parts = links.findByRouteIdOrderByPositionAsc(route.id);
        if (parts.isEmpty()) {
            throw new PatrolApiException(HttpStatus.CONFLICT, "ROUTE_EMPTY", "Recorrido sin puntos");
        }
        List<Checkpoint> points = new ArrayList<>();
        for (RouteCheckpoint part : parts) {
            Checkpoint checkpoint = checkpoints.findLockedByIdAndComplexId(part.checkpointId, complexId)
                    .orElseThrow(() -> new PatrolApiException(
                            HttpStatus.NOT_FOUND, "CHECKPOINT_NOT_FOUND", "Punto no encontrado"));
            points.add(checkpoint);
        }
        return points;
    }

    private void insertOccurrencePoints(UUID occurrenceId, UUID complexId, List<Checkpoint> points) {
        for (int position = 0; position < points.size(); position++) {
            Checkpoint point = points.get(position);
            db.insertPoint(occurrenceId, complexId, point.id, position + 1, point.name);
        }
    }

    @Transactional
    public void cancelUnstartedForRoute(UUID complexId, UUID routeId) {
        db.lockCalendar(complexId);
        Instant now = clock.instant();
        db.deleteUnstartedForRoute(routeId, now);
        List<PatrolOccurrence> remaining = db.allForUpdate(complexId);
        for (int i = 0; i < remaining.size(); i++) {
            PatrolOccurrence occurrence = remaining.get(i);
            Instant next = null;
            for (int j = i + 1; j < remaining.size(); j++) {
                if (remaining.get(j).scheduledAt().isAfter(occurrence.scheduledAt())) {
                    next = remaining.get(j).scheduledAt();
                    break;
                }
            }
            Instant deadline = next == null
                    ? occurrence.scheduledAt().plus(3, ChronoUnit.HOURS)
                    : next;
            if (!deadline.equals(occurrence.deadlineAt()) && now.isBefore(occurrence.earliestStartAt())) {
                db.deadline(occurrence.id(), deadline);
            }
        }
    }

    @Transactional
    public void ensureScheduled(PatrolRoute route, List<PatrolRouteSchedule> schedules, int weeks) {
        if (!route.active) return;
        Instant now = clock.instant();
        db.lockCalendar(route.complexId);
        List<PatrolOccurrence> existing = db.allForUpdate(route.complexId);
        LocalDate currentMonday = now.atZone(ZONE).toLocalDate()
                .with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (int weekOffset = 0; weekOffset < weeks; weekOffset++) {
            LocalDate week = currentMonday.plusWeeks(weekOffset);
            CreatePatrolBatchRequest batch = new CreatePatrolBatchRequest();
            batch.setWeekStartDate(week);
            batch.setRouteIds(List.of(route.id));
            List<CreatePatrolBatchRequest.Entry> entries = new ArrayList<>();
            for (PatrolRouteSchedule schedule : schedules) {
                for (String dayValue : schedule.daysOfWeek.split(",")) {
                    int day = Integer.parseInt(dayValue);
                    LocalDate date = week.plusDays(day - 1L);
                    OffsetDateTime scheduledAt = date.atTime(schedule.scheduleTime).atZone(ZONE).toOffsetDateTime();
                    Instant scheduled = scheduledAt.toInstant();
                    if (scheduled.isBefore(now)) continue;
                    CreatePatrolBatchRequest.Entry entry = new CreatePatrolBatchRequest.Entry();
                    entry.setRouteId(route.id);
                    entry.setScheduledAt(scheduledAt.toString());
                    entries.add(entry);
                }
            }
            batch.setOccurrences(entries);
            create(route.complexId, route.createdBy, batch, true);
        }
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
