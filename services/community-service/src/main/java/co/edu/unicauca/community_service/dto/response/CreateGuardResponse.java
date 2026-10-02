package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.MembershipRole;

public record CreateGuardResponse(
        UUID membershipId,
        UUID userId,
        String email,
        String nombres,
        MembershipRole role) {
}
