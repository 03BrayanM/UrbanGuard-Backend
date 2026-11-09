package co.edu.unicauca.community_service.service;

import java.util.UUID;

public record GuardMembershipSnapshot(UUID membershipId, UUID userId, String organizationId) {
}
