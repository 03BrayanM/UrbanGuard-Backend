package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;

public record PatrolShiftRoundResponse(String routeName, PatrolGuardRefResponse guard,
        Instant scheduledAt, Instant startedAt, String status, String reason,
        int pointsScanned, int pointsExpected) {}
