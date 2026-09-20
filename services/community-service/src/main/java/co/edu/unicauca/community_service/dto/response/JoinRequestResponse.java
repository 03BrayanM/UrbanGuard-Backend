package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.JoinRequest;
import co.edu.unicauca.community_service.entity.JoinRequestStatus;

public record JoinRequestResponse(
        UUID id, UUID userId, UUID complexId, UUID unitId, String unit,
        String complexName, String applicantName, String applicantEmail,
        java.time.Instant createdAt, JoinRequestStatus status, boolean roleSyncPending,
        boolean organizationSyncPending) {
    public static JoinRequestResponse from(JoinRequest request, String applicantName, String applicantEmail) {
        return new JoinRequestResponse(request.getId(), request.getUserId(),
                request.getComplex().getId(), request.getUnit().getId(),
                request.getUnit().getIdentifier(), request.getComplex().getName(),
                applicantName, applicantEmail, request.getCreatedAt(), request.getStatus(),
                request.isRoleSyncPending(), request.isOrganizationSyncPending());
    }
}
