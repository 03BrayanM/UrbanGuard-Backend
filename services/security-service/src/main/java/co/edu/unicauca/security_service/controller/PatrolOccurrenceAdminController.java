package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.request.CreatePatrolBatchRequest;
import co.edu.unicauca.security_service.dto.response.PatrolOccurrenceView;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.service.PatrolOccurrenceStore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/patrol-occurrences")
public class PatrolOccurrenceAdminController {
    private final CommunityAuthorizationClient authorization;
    private final PatrolOccurrenceStore store;

    public PatrolOccurrenceAdminController(CommunityAuthorizationClient authorization, PatrolOccurrenceStore store) {
        this.authorization = authorization;
        this.store = store;
    }
    @PostMapping("/batches")
    public ResponseEntity<List<PatrolOccurrenceView>> create(@PathVariable UUID complexId,
            @RequestAttribute("patrolAdminActor") UUID actor, @Valid @RequestBody CreatePatrolBatchRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(store.create(complexId, actor, body));
    }
    @GetMapping
    public List<PatrolOccurrenceView> list(@PathVariable UUID complexId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return store.list(complexId, from, to, null);
    }
    @ModelAttribute
    public void authorize(@PathVariable UUID complexId, @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue()))
            throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
        request.setAttribute("patrolAdminActor", authorization.requireAdmin(complexId, bearer));
    }
}
