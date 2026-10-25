package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.request.CreateCheckpointScanRequest;
import co.edu.unicauca.security_service.dto.response.PatrolExecutionView;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.service.PatrolExecutionStore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/patrol-executions")
public class PatrolExecutionController {
    private final CommunityAuthorizationClient authorization;
    private final PatrolExecutionStore store;
    public PatrolExecutionController(CommunityAuthorizationClient authorization, PatrolExecutionStore store) {
        this.authorization = authorization;
        this.store = store;
    }
    @GetMapping("/active")
    public ResponseEntity<PatrolExecutionView> active(@PathVariable UUID complexId,
            @RequestAttribute("patrolGuardActor") UUID guard) {
        PatrolExecutionView value = store.active(complexId, guard);
        return value == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(value);
    }
    @GetMapping("/mine")
    public java.util.List<PatrolExecutionView> mine(@PathVariable UUID complexId,
            @RequestAttribute("patrolGuardActor") UUID guard) {
        return store.mine(complexId, guard);
    }
    @GetMapping("/{executionId}")
    public PatrolExecutionView detail(@PathVariable UUID complexId, @PathVariable UUID executionId,
            @RequestAttribute("patrolGuardActor") UUID guard) {
        return store.detail(complexId, executionId, guard);
    }
    @PostMapping("/{executionId}/scans")
    public ResponseEntity<String> scan(@PathVariable UUID complexId, @PathVariable UUID executionId,
            @RequestAttribute("patrolGuardActor") UUID guard,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CreateCheckpointScanRequest body) {
        var result = store.scan(complexId, executionId, guard, body.getUid(), key);
        return ResponseEntity.status(result.status()).contentType(MediaType.APPLICATION_JSON).body(result.json());
    }
    @PostMapping("/{executionId}/finish")
    public PatrolExecutionView finish(@PathVariable UUID complexId, @PathVariable UUID executionId,
            @RequestAttribute("patrolGuardActor") UUID guard) {
        return store.finish(complexId, executionId, guard);
    }
    @ModelAttribute
    public void authorize(@PathVariable UUID complexId, @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue()))
            throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
        request.setAttribute("patrolGuardActor", authorization.requireGuard(complexId, bearer));
    }
}
