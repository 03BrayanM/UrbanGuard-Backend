package co.edu.unicauca.community_service.dto.response;

import java.util.Set;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.MembershipRole;

public record CreateComplexResponse(UUID complexId, UUID membershipId, Set<MembershipRole> roles) {
}
