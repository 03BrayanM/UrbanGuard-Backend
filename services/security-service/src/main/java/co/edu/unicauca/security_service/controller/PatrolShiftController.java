package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.response.PatrolGuardSummaryResponse;
import co.edu.unicauca.security_service.dto.response.PatrolShiftDetailResponse;
import co.edu.unicauca.security_service.dto.response.PatrolShiftSummaryResponse;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.service.PatrolShiftService;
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
@RequestMapping("/api/security/complexes/{complexId}")
public class PatrolShiftController {
    private final CommunityAuthorizationClient authorization;
    private final PatrolShiftService service;

    public PatrolShiftController(CommunityAuthorizationClient authorization, PatrolShiftService service) {
        this.authorization = authorization;
        this.service = service;
    }

    @GetMapping("/patrol-shifts")
    public List<PatrolShiftSummaryResponse> list(@PathVariable UUID complexId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID guardId,
            @RequestParam(defaultValue = "false") boolean onlyIncomplete,
            @RequestParam(required = false) String status) {
        return service.list(complexId, from, to, guardId, onlyIncomplete, status);
    }

    @GetMapping("/patrol-shifts/detail")
    public PatrolShiftDetailResponse detail(@PathVariable UUID complexId,
            @RequestParam String shiftType,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.detail(complexId, shiftType, date);
    }

    @GetMapping("/patrol-guards/{guardId}/summary")
    public PatrolGuardSummaryResponse guardSummary(@PathVariable UUID complexId,
            @PathVariable UUID guardId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.guardSummary(complexId, guardId, from, to);
    }

    @ModelAttribute
    public void authorize(@PathVariable UUID complexId, @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue())) {
            throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
        }
        authorization.requireAdmin(complexId, bearer);
    }
}
