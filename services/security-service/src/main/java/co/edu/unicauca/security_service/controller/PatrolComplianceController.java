package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.response.PatrolCompliance;
import co.edu.unicauca.security_service.dto.response.PatrolComplianceDetailResponse;
import co.edu.unicauca.security_service.dto.response.PatrolComplianceSummaryResponse;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.service.PatrolComplianceService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/patrol-compliance")
public class PatrolComplianceController {
    private final CommunityAuthorizationClient authorization;
    private final PatrolComplianceService service;

    public PatrolComplianceController(CommunityAuthorizationClient authorization,
            PatrolComplianceService service) {
        this.authorization = authorization;
        this.service = service;
    }

    @GetMapping
    public List<PatrolComplianceSummaryResponse> list(@PathVariable UUID complexId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID routeId,
            @RequestParam(required = false) PatrolCompliance compliance) {
        return service.list(complexId, from, to, routeId, compliance);
    }

    @GetMapping("/{occurrenceId}")
    public PatrolComplianceDetailResponse detail(@PathVariable UUID complexId,
            @PathVariable UUID occurrenceId) {
        return service.detail(complexId, occurrenceId);
    }

    @ModelAttribute
    public void authorize(@PathVariable UUID complexId, @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue()))
            throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
        request.setAttribute("patrolComplianceAdmin", authorization.requireAdmin(complexId, bearer));
    }
}
