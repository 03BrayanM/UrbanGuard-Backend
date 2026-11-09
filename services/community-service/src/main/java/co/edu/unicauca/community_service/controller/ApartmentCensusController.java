package co.edu.unicauca.community_service.controller;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.response.ApartmentCensusUnitResponse;
import co.edu.unicauca.community_service.service.ApartmentCensusAccess;
import co.edu.unicauca.community_service.service.ApartmentCensusService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/census")
public class ApartmentCensusController {

    private final ApartmentCensusService census;
    private final ApartmentCensusAccess access;

    public ApartmentCensusController(ApartmentCensusService census, ApartmentCensusAccess access) {
        this.census = census;
        this.access = access;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<ApartmentCensusUnitResponse> list(
            @PathVariable UUID complexId,
            @RequestParam(required = false, defaultValue = "activos") String estado,
            @AuthenticationPrincipal Jwt jwt) {
        access.requireAccess(complexId, jwt.getTokenValue(), estado);
        return census.list(complexId, estado);
    }
}
