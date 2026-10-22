package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.response.PatrolExecutionView;
import co.edu.unicauca.security_service.dto.response.PatrolOccurrenceView;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.service.PatrolExecutionStore;
import co.edu.unicauca.security_service.service.PatrolOccurrenceStore;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/patrol-occurrences")
public class PatrolOccurrenceGuardController {
    private final CommunityAuthorizationClient authorization;
    private final PatrolOccurrenceStore occurrences;
    private final PatrolExecutionStore executions;
    private final Clock clock;

    public PatrolOccurrenceGuardController(CommunityAuthorizationClient authorization,
            PatrolOccurrenceStore occurrences, PatrolExecutionStore executions, Clock clock) {
        this.authorization = authorization;
        this.occurrences = occurrences;
        this.executions = executions;
        this.clock = clock;
    }
    @GetMapping("/available")
    public List<PatrolOccurrenceView> available(@PathVariable UUID complexId,
            @RequestAttribute("patrolGuardActor") UUID guard,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate today = clock.instant().atZone(PatrolOccurrenceStore.ZONE).toLocalDate();
        List<PatrolOccurrenceView> result = occurrences.list(complexId, from == null ? today : from,
                to == null ? today.plusDays(7) : to, guard);
        if (from != null || to != null) return result;
        return result.stream().filter(item -> "SCHEDULED".equals(item.status())
                || "IN_PROGRESS".equals(item.status())).toList();
    }
    @PostMapping("/{occurrenceId}/start")
    public ResponseEntity<PatrolExecutionView> start(@PathVariable UUID complexId, @PathVariable UUID occurrenceId,
            @RequestAttribute("patrolGuardActor") UUID guard) {
        return ResponseEntity.status(HttpStatus.CREATED).body(executions.start(complexId, occurrenceId, guard));
    }
    @ModelAttribute
    public void authorize(@PathVariable UUID complexId, @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue()))
            throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
        request.setAttribute("patrolGuardActor", authorization.requireGuard(complexId, bearer));
    }
}
