package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.response.PatrolCompliance;
import co.edu.unicauca.security_service.dto.response.PatrolComplianceCheckpointResponse;
import co.edu.unicauca.security_service.dto.response.PatrolComplianceDetailResponse;
import co.edu.unicauca.security_service.dto.response.PatrolComplianceSummaryResponse;
import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.repository.PatrolComplianceRepository;
import co.edu.unicauca.security_service.repository.PatrolComplianceRepository.SummaryFacts;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatrolComplianceService {
    private final PatrolComplianceRepository repository;
    private final Clock clock;

    public PatrolComplianceService(PatrolComplianceRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PatrolComplianceSummaryResponse> list(UUID complexId, LocalDate from, LocalDate to,
            UUID routeId, PatrolCompliance compliance) {
        if (from == null || to == null || from.isAfter(to) || ChronoUnit.DAYS.between(from, to) >= 31)
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "Rango de fechas inválido");
        Instant begin;
        Instant end;
        try {
            begin = from.atStartOfDay(PatrolOccurrenceStore.ZONE).toInstant();
            end = to.plusDays(1).atStartOfDay(PatrolOccurrenceStore.ZONE).toInstant();
        } catch (DateTimeException ex) {
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "Rango de fechas inválido");
        }
        Instant now = clock.instant();
        return repository.range(complexId, begin, end, routeId).stream()
                .map(facts -> summary(facts, now))
                .filter(value -> compliance == null || value.compliance() == compliance)
                .toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PatrolComplianceDetailResponse detail(UUID complexId, UUID occurrenceId) {
        Instant now = clock.instant();
        SummaryFacts facts = repository.detail(complexId, occurrenceId)
                .orElseThrow(() -> new PatrolApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Recurso no encontrado"));
        PatrolComplianceSummaryResponse summary = summary(facts, now);
        List<PatrolComplianceCheckpointResponse> points = repository.checkpoints(complexId, occurrenceId)
                .stream().map(point -> new PatrolComplianceCheckpointResponse(point.checkpointId(),
                        point.position(), point.name(), point.scannedAt())).toList();
        if (points.size() != summary.expectedCheckpoints()
                || points.stream().filter(point -> point.scannedAt() != null).count() != summary.completedCheckpoints())
            throw new IllegalStateException("Snapshot de cumplimiento inconsistente");
        return new PatrolComplianceDetailResponse(summary.occurrenceId(), summary.routeId(),
                summary.routeName(), summary.scheduledAt(), facts.occurrence().earliestStartAt(),
                summary.deadlineAt(), summary.status(), summary.compliance(),
                summary.expectedCheckpoints(), summary.completedCheckpoints(), summary.guardId(),
                summary.startedAt(), summary.completedAt(), points);
    }

    private static PatrolComplianceSummaryResponse summary(SummaryFacts facts, Instant now) {
        if (facts.expectedCheckpoints() <= 0 || facts.completedCheckpoints() < 0
                || facts.completedCheckpoints() > facts.expectedCheckpoints()
                || (facts.execution() == null && facts.completedCheckpoints() != 0))
            throw new IllegalStateException("Datos de cumplimiento inconsistentes");
        String status = PatrolOccurrenceStore.effectiveStatus(facts.occurrence(), facts.execution(), now);
        if ("COMPLETED".equals(status) && facts.completedCheckpoints() != facts.expectedCheckpoints())
            throw new IllegalStateException("Ejecución completada sin todos los puntos");
        PatrolCompliance result = switch (status) {
            case "SCHEDULED", "IN_PROGRESS" -> PatrolCompliance.PENDING;
            case "COMPLETED" -> PatrolCompliance.COMPLIANT;
            case "NOT_PERFORMED", "INCOMPLETE" -> PatrolCompliance.NON_COMPLIANT;
            default -> throw new IllegalStateException("Estado de patrullaje desconocido");
        };
        var occurrence = facts.occurrence();
        var execution = facts.execution();
        return new PatrolComplianceSummaryResponse(occurrence.id(), occurrence.routeId(),
                occurrence.routeName(), occurrence.scheduledAt(), occurrence.deadlineAt(), status,
                result, facts.expectedCheckpoints(), facts.completedCheckpoints(),
                execution == null ? null : execution.guardId(),
                execution == null ? null : execution.startedAt(),
                execution == null ? null : execution.completedAt());
    }
}
