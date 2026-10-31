package co.edu.unicauca.security_service.dto.response;

import java.util.List;

public record PatrolShiftDetailResponse(String status, int expectedRounds, int completedRounds,
        int pointsExpected, int pointsScanned, Boolean goalMet, List<PatrolShiftRoundResponse> rounds) {}
