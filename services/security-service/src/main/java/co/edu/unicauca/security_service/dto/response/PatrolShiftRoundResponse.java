package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Una ronda esperada dentro del detalle de un turno (HU-032).
 *
 * [occurrenceId] enlaza la ronda con el detalle de cumplimiento por puntos
 * (GET /api/complexes/{complexId}/patrol-compliance/{occurrenceId}); puede ser
 * null en respuestas antiguas, por lo que el cliente debe tolerarlo.
 */
public record PatrolShiftRoundResponse(String routeName, PatrolGuardRefResponse guard,
        Instant scheduledAt, Instant startedAt, String status, String reason,
        int pointsScanned, int pointsExpected, UUID occurrenceId,
        List<PatrolShiftIncidentResponse> incidents) {}
