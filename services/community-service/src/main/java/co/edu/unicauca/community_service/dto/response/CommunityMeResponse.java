package co.edu.unicauca.community_service.dto.response;

import java.util.List;

public record CommunityMeResponse(
        List<ComplexSummaryResponse> memberships,
        List<JoinRequestResponse> pendingRequests,
        boolean tokenRefreshRequired) {
}
