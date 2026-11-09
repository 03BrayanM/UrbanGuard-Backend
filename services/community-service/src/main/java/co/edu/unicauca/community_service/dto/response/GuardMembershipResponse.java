package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;

public record GuardMembershipResponse(
        UUID membershipId,
        UUID userId,
        String email,
        String nombres,
        String apellidos,
        boolean active) {
}
