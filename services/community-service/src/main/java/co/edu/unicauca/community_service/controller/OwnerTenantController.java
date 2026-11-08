package co.edu.unicauca.community_service.controller;

import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateOwnerTenantRequest;
import co.edu.unicauca.community_service.dto.response.CreateOwnerTenantResponse;
import co.edu.unicauca.community_service.service.OwnerTenantService;
import co.edu.unicauca.community_service.service.PqrsAdminAccess;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/units/{unitId}/residents")
public class OwnerTenantController {

    private final OwnerTenantService residents;
    private final PqrsAdminAccess adminAccess;
    private final StrictRequestParser parser;

    public OwnerTenantController(
            OwnerTenantService residents, PqrsAdminAccess adminAccess, StrictRequestParser parser) {
        this.residents = residents;
        this.adminAccess = adminAccess;
        this.parser = parser;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("isAuthenticated()")
    public CreateOwnerTenantResponse create(
            @PathVariable UUID complexId,
            @PathVariable UUID unitId,
            @RequestBody String body,
            @AuthenticationPrincipal Jwt jwt) {
        adminAccess.requireAdmin(complexId, jwt.getTokenValue());
        CreateOwnerTenantRequest request = parser.parse(body, CreateOwnerTenantRequest.class);
        return residents.create(complexId, unitId, request);
    }
}
