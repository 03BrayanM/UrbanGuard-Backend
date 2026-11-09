package co.edu.unicauca.community_service.controller;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.response.ApartmentCensusUnitResponse;
import co.edu.unicauca.community_service.service.ApartmentCensusService;
import co.edu.unicauca.community_service.service.PqrsAdminAccess;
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
    private final PqrsAdminAccess adminAccess;

    public ApartmentCensusController(ApartmentCensusService census, PqrsAdminAccess adminAccess) {
        this.census = census;
        this.adminAccess = adminAccess;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<ApartmentCensusUnitResponse> list(
            @PathVariable UUID complexId,
            @RequestParam(required = false, defaultValue = "activos") String estado,
            @AuthenticationPrincipal Jwt jwt) {
        adminAccess.requireAdmin(complexId, jwt.getTokenValue());
        return census.list(complexId, estado);
    }
}
