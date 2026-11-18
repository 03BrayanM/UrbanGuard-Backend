package co.edu.unicauca.community_service.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.PackageRecipientAuthorizationRequest;
import co.edu.unicauca.community_service.dto.response.PackageRecipientAuthorizationResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/complexes/{complexId}/package-recipient-authorizations")
public class PackageRecipientAuthorizationController {
    private final UnitRepository units;
    private final MembershipRepository memberships;
    private final StrictRequestParser parser;
    private final String internalKey;

    public PackageRecipientAuthorizationController(UnitRepository units, MembershipRepository memberships,
            StrictRequestParser parser, @Value("${app.security.internal-key:}") String internalKey) {
        this.units = units;
        this.memberships = memberships;
        this.parser = parser;
        this.internalKey = internalKey;
    }

    @PostMapping
    public PackageRecipientAuthorizationResponse authorize(@PathVariable UUID complexId,
            @RequestHeader(value = "X-Internal-Key", required = false) String providedKey,
            @RequestBody String body) {
        if (internalKey == null || internalKey.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Validación interna no disponible");
        }
        if (providedKey == null || !MessageDigest.isEqual(
                internalKey.getBytes(StandardCharsets.UTF_8), providedKey.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }
        PackageRecipientAuthorizationRequest request = parser.parse(body,
                PackageRecipientAuthorizationRequest.class);
        boolean unitInComplex = units.findByIdAndComplex_Id(request.unitId(), complexId).isPresent();
        boolean activeResidentInUnit = memberships
                .existsByUserIdAndComplex_IdAndRoleAndActiveTrueAndUnitReference_Id(
                        request.residentId(), complexId, MembershipRole.RESIDENT, request.unitId());
        return new PackageRecipientAuthorizationResponse(unitInComplex && activeResidentInUnit);
    }
}
