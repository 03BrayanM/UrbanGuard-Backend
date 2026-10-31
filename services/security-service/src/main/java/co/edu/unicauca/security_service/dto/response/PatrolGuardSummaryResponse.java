package co.edu.unicauca.security_service.dto.response;

import java.util.List;

public record PatrolGuardSummaryResponse(String guardName, int roundsPerformed,
        int shiftsWithParticipation, double averageRoundsPerShift, List<String> routes) {}
