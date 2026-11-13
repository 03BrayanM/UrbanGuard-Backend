package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.response.PatrolGuardRefResponse;
import co.edu.unicauca.security_service.dto.response.PatrolGuardSummaryResponse;
import co.edu.unicauca.security_service.dto.response.PatrolShiftDetailResponse;
import co.edu.unicauca.security_service.dto.response.PatrolShiftIncidentResponse;
import co.edu.unicauca.security_service.dto.response.PatrolShiftRoundResponse;
import co.edu.unicauca.security_service.dto.response.PatrolShiftSummaryResponse;
import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.repository.PatrolShiftRepository;
import co.edu.unicauca.security_service.repository.PatrolShiftRepository.RoundFacts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatrolShiftService {
    private static final LocalTime DAY_START = LocalTime.of(6, 0);
    private static final LocalTime NIGHT_START = LocalTime.of(18, 0);
    private final PatrolShiftRepository repository;
    private final Clock clock;

    public PatrolShiftService(PatrolShiftRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PatrolShiftSummaryResponse> list(UUID complexId, LocalDate from, LocalDate to,
            UUID guardId, boolean onlyIncomplete) {
        return list(complexId, from, to, guardId, onlyIncomplete, null);
    }

    @Transactional(readOnly = true)
    public List<PatrolShiftSummaryResponse> list(UUID complexId, LocalDate from, LocalDate to,
            UUID guardId, boolean onlyIncomplete, String status) {
        validateRange(from, to);
        validateStatus(status);
        List<RoundFacts> rounds = roundsForRange(complexId, from, to);
        Map<ShiftKey, List<RoundFacts>> grouped = rounds.stream()
                .collect(Collectors.groupingBy(PatrolShiftService::shiftKey));
        Instant now = clock.instant();
        return grouped.entrySet().stream()
                .filter(entry -> !entry.getKey().date().isBefore(from) && !entry.getKey().date().isAfter(to))
                .filter(entry -> guardId == null || entry.getValue().stream()
                        .anyMatch(round -> guardId.equals(round.guardId())))
                .map(entry -> summary(entry.getKey(), entry.getValue(), now))
                .filter(value -> !onlyIncomplete || Boolean.FALSE.equals(value.goalMet()))
                .filter(value -> status == null || status.equals(value.status()))
                .sorted(Comparator.comparing(PatrolShiftSummaryResponse::date).reversed()
                        .thenComparing(value -> "NIGHT".equals(value.shiftType()) ? 0 : 1))
                .toList();
    }

    @Transactional(readOnly = true)
    public PatrolShiftDetailResponse detail(UUID complexId, String shiftType, LocalDate date) {
        ShiftKey key = shiftKey(shiftType, date);
        Instant start = shiftStart(key).atZone(PatrolOccurrenceStore.ZONE).toInstant();
        Instant end = shiftEnd(key).atZone(PatrolOccurrenceStore.ZONE).toInstant();
        List<RoundFacts> rounds = repository.range(complexId, start, end);
        if (rounds.isEmpty()) {
            throw notFound("Turno no encontrado");
        }
        Instant now = clock.instant();
        ShiftValues values = values(key, rounds, now);
        Map<UUID, List<PatrolShiftRepository.IncidentFacts>> incidentsByOccurrence =
                repository.incidents(complexId, rounds.stream().map(RoundFacts::occurrenceId).toList())
                        .stream()
                        .collect(Collectors.groupingBy(PatrolShiftRepository.IncidentFacts::occurrenceId));
        List<PatrolShiftRoundResponse> roundResponses = rounds.stream()
                .sorted(Comparator.comparing(RoundFacts::scheduledAt))
                .map(round -> roundResponse(round, now,
                        incidentsByOccurrence.getOrDefault(round.occurrenceId(), List.of())))
                .toList();
        return new PatrolShiftDetailResponse(values.status(), values.expectedRounds(),
                values.completedRounds(), values.pointsExpected(), values.pointsScanned(),
                values.goalMet(), roundResponses);
    }

    @Transactional(readOnly = true)
    public PatrolGuardSummaryResponse guardSummary(UUID complexId, UUID guardId,
            LocalDate from, LocalDate to) {
        validateRange(from, to);
        String guardName = repository.guardName(complexId, guardId)
                .orElseThrow(() -> notFound("Vigilante no encontrado"));
        List<RoundFacts> rounds = roundsForRange(complexId, from, to).stream()
                .filter(round -> guardId.equals(round.guardId()))
                .toList();
        Set<ShiftKey> shifts = rounds.stream().map(PatrolShiftService::shiftKey)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> routes = rounds.stream().map(RoundFacts::routeName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        double average = shifts.isEmpty() ? 0.0 : (double) rounds.size() / shifts.size();
        return new PatrolGuardSummaryResponse(guardName, rounds.size(), shifts.size(),
                average, List.copyOf(routes));
    }

    private List<RoundFacts> roundsForRange(UUID complexId, LocalDate from, LocalDate to) {
        Instant start = from.atTime(DAY_START).atZone(PatrolOccurrenceStore.ZONE).toInstant();
        Instant end = to.plusDays(1).atTime(DAY_START).atZone(PatrolOccurrenceStore.ZONE).toInstant();
        return repository.range(complexId, start, end);
    }

    private static PatrolShiftSummaryResponse summary(ShiftKey key, List<RoundFacts> rounds, Instant now) {
        ShiftValues value = values(key, rounds, now);
        return new PatrolShiftSummaryResponse(key.type(), key.date(), value.status(),
                value.expectedRounds(), value.completedRounds(), value.pointsExpected(),
                value.pointsScanned(), value.goalMet());
    }

    private static ShiftValues values(ShiftKey key, List<RoundFacts> rounds, Instant now) {
        for (RoundFacts round : rounds) {
            String roundStatus = roundStatus(round, now);
            if (round.pointsExpected() <= 0 || round.pointsScanned() < 0
                    || round.pointsScanned() > round.pointsExpected()
                    || (round.guardId() == null && round.pointsScanned() != 0)
                    || ("COMPLETED".equals(roundStatus)
                            && round.pointsScanned() != round.pointsExpected())) {
                throw new IllegalStateException("Snapshot de cumplimiento inconsistente");
            }
        }
        int completed = (int) rounds.stream()
                .filter(round -> "COMPLETED".equals(roundStatus(round, now)))
                .count();
        int pointsExpected = rounds.stream().mapToInt(RoundFacts::pointsExpected).sum();
        int pointsScanned = rounds.stream().mapToInt(RoundFacts::pointsScanned).sum();
        boolean closed = !now.isBefore(shiftEnd(key).atZone(PatrolOccurrenceStore.ZONE).toInstant());
        return new ShiftValues(closed ? "CLOSED" : "PENDING", rounds.size(), completed,
                pointsExpected, pointsScanned, closed ? pointsScanned >= pointsExpected : null);
    }

    private static PatrolShiftRoundResponse roundResponse(
            RoundFacts round, Instant now, List<PatrolShiftRepository.IncidentFacts> incidents) {
        String status = roundStatus(round, now);
        String reason = switch (status) {
            case "COMPLETED", "PENDING" -> null;
            case "INCOMPLETE" -> round.guardId() == null
                    ? "NOT_PERFORMED"
                    : ("POINTS_MISSING".equals(round.completionReason())
                            ? "MISSING_POINTS" : "OUT_OF_SCHEDULE");
            default -> throw new IllegalStateException("Estado de ronda desconocido: " + status);
        };
        PatrolGuardRefResponse guard = round.guardId() == null ? null
                : new PatrolGuardRefResponse(round.guardId(),
                        round.guardName() == null || round.guardName().isBlank()
                                ? round.guardId().toString() : round.guardName());
        List<PatrolShiftIncidentResponse> incidentResponses = incidents.stream()
                .map(incident -> new PatrolShiftIncidentResponse(
                        incident.reportId(), incident.category(), incident.description(),
                        incident.reportedAt(), incident.guardName()))
                .toList();
        return new PatrolShiftRoundResponse(round.routeName(), guard, round.scheduledAt(),
                round.startedAt(), status, reason, round.pointsScanned(), round.pointsExpected(),
                round.occurrenceId(), incidentResponses);
    }

    private static String roundStatus(RoundFacts round, Instant now) {
        if (round.completedAt() != null) {
            return "POINTS_MISSING".equals(round.completionReason()) ? "INCOMPLETE" : "COMPLETED";
        }
        if (!now.isBefore(round.deadlineAt())) {
            return "INCOMPLETE";
        }
        return "PENDING";
    }

    private static ShiftKey shiftKey(RoundFacts round) {
        var local = round.scheduledAt().atZone(PatrolOccurrenceStore.ZONE);
        if (!local.toLocalTime().isBefore(NIGHT_START)) {
            return new ShiftKey("NIGHT", local.toLocalDate());
        }
        if (local.toLocalTime().isBefore(DAY_START)) {
            return new ShiftKey("NIGHT", local.toLocalDate().minusDays(1));
        }
        return new ShiftKey("DAY", local.toLocalDate());
    }

    private static ShiftKey shiftKey(String shiftType, LocalDate date) {
        if (date == null || (!"DAY".equals(shiftType) && !"NIGHT".equals(shiftType))) {
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_SHIFT", "Tipo o fecha de turno inválidos");
        }
        return new ShiftKey(shiftType, date);
    }

    private static java.time.LocalDateTime shiftStart(ShiftKey key) {
        return key.date().atTime("DAY".equals(key.type()) ? DAY_START : NIGHT_START);
    }

    private static java.time.LocalDateTime shiftEnd(ShiftKey key) {
        return "DAY".equals(key.type())
                ? key.date().atTime(NIGHT_START)
                : key.date().plusDays(1).atTime(DAY_START);
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)
                || ChronoUnit.DAYS.between(from, to) >= 31) {
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "Rango de fechas inválido");
        }
    }

    private static void validateStatus(String status) {
        if (status != null && !"CLOSED".equals(status) && !"PENDING".equals(status)) {
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Estado de turno inválido");
        }
    }

    private static PatrolApiException notFound(String message) {
        return new PatrolApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    private record ShiftKey(String type, LocalDate date) {}
    private record ShiftValues(String status, int expectedRounds, int completedRounds,
            int pointsExpected, int pointsScanned, Boolean goalMet) {}
}
