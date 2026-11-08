package co.edu.unicauca.community_service.controller;

import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.UpdateUnitRequest;
import co.edu.unicauca.community_service.dto.response.CreateUnitResponse;
import co.edu.unicauca.community_service.dto.response.UpdateUnitResponse;
import co.edu.unicauca.community_service.service.PqrsAdminAccess;
import co.edu.unicauca.community_service.service.UnitService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/units")
public class UnitController {

    private final UnitService units;
    private final PqrsAdminAccess adminAccess;
    private final StrictRequestParser parser;

    public UnitController(UnitService units, PqrsAdminAccess adminAccess, StrictRequestParser parser) {
        this.units = units;
        this.adminAccess = adminAccess;
        this.parser = parser;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("isAuthenticated()")
    public CreateUnitResponse create(
            @PathVariable UUID complexId, @AuthenticationPrincipal Jwt jwt) {
        adminAccess.requireAdmin(complexId, jwt.getTokenValue());
        return units.create(complexId);
    }

    @PatchMapping("/{unitId}")
    @PreAuthorize("isAuthenticated()")
    public UpdateUnitResponse rename(
            @PathVariable UUID complexId, @PathVariable UUID unitId,
            @RequestBody String body, @AuthenticationPrincipal Jwt jwt) {
        adminAccess.requireAdmin(complexId, jwt.getTokenValue());
        UpdateUnitRequest request = parser.parse(body, UpdateUnitRequest.class);
        return units.rename(complexId, unitId, request);
    }
}
