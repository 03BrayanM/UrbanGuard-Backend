package co.edu.unicauca.community_service.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.MembershipAuthorizationRequest;
import co.edu.unicauca.community_service.dto.response.MembershipAuthorizationResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/complexes/{complexId}/membership-authorizations")
public class MembershipAuthorizationController {
    private final IdentityClient identity;
    private final MembershipRepository memberships;
    private final StrictRequestParser parser;
    private final String internalKey;

    public MembershipAuthorizationController(IdentityClient identity, MembershipRepository memberships,
            StrictRequestParser parser, @Value("${app.security.internal-key:}") String internalKey) {
        this.identity = identity;
        this.memberships = memberships;
        this.parser = parser;
        this.internalKey = internalKey;
    }

    @PostMapping
    public MembershipAuthorizationResponse authorize(@PathVariable UUID complexId,
            @RequestHeader(value = "X-Internal-Key", required = false) String providedKey,
            @RequestBody String body, @AuthenticationPrincipal Jwt jwt) {
        if (internalKey == null || internalKey.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Autorización interna no disponible");
        }
        if (providedKey == null || !MessageDigest.isEqual(
                internalKey.getBytes(StandardCharsets.UTF_8), providedKey.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }
        MembershipAuthorizationRequest request = parser.parse(body, MembershipAuthorizationRequest.class);
        if (!"ADMIN".equals(request.requiredRole()) && !"GUARD".equals(request.requiredRole())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Rol requerido inválido");
        }
        UUID actorId = identity.currentUserId(jwt.getTokenValue());
        boolean authorized = memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                actorId, complexId, MembershipRole.valueOf(request.requiredRole()));
        return new MembershipAuthorizationResponse(actorId, authorized);
    }
}
