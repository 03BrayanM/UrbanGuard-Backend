package co.edu.unicauca.security_service.dto.response;

import java.time.LocalDate;

public record PatrolShiftSummaryResponse(String shiftType, LocalDate date, String status,
        int expectedRounds, int completedRounds, int pointsExpected, int pointsScanned,
        Boolean goalMet) {}
