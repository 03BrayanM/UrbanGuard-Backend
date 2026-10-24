package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.request.CreatePatrolRouteRequest;
import co.edu.unicauca.security_service.dto.response.PatrolRouteView;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.service.PatrolRouteStore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/patrol-routes")
public class PatrolRouteController {
    private final CommunityAuthorizationClient authorization;
    private final PatrolRouteStore store;

    public PatrolRouteController(CommunityAuthorizationClient authorization, PatrolRouteStore store) {
        this.authorization = authorization;
        this.store = store;
    }

    @PostMapping
    public ResponseEntity<PatrolRouteView> create(@PathVariable UUID complexId,
            @RequestAttribute("patrolRouteActor") UUID actor, @Valid @RequestBody CreatePatrolRouteRequest request) {
        PatrolRouteView created = store.create(complexId, request, actor);
        return ResponseEntity.created(URI.create("/api/complexes/" + complexId + "/patrol-routes/" + created.routeId()))
                .body(created);
    }

    @GetMapping
    public List<PatrolRouteView> list(@PathVariable UUID complexId) { return store.list(complexId); }

    @GetMapping("/{routeId}")
    public PatrolRouteView detail(@PathVariable UUID complexId, @PathVariable UUID routeId) {
        return store.detail(complexId, routeId);
    }

    @org.springframework.web.bind.annotation.PutMapping("/{routeId}")
    public PatrolRouteView update(@PathVariable UUID complexId, @PathVariable UUID routeId,
            @Valid @RequestBody co.edu.unicauca.security_service.dto.request.UpdatePatrolRouteRequest request) {
        return store.update(complexId, routeId, request);
    }

    @org.springframework.web.bind.annotation.PatchMapping("/{routeId}")
    public PatrolRouteView patch(@PathVariable UUID complexId, @PathVariable UUID routeId,
            @RequestBody java.util.Map<String, Object> body) {
        if (body.containsKey("active")) {
            boolean active = Boolean.parseBoolean(String.valueOf(body.get("active")));
            return store.toggleActive(complexId, routeId, active);
        }
        return store.detail(complexId, routeId);
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/{routeId}")
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID complexId, @PathVariable UUID routeId) {
        store.delete(complexId, routeId);
    }

    @ModelAttribute
    public void authorize(@PathVariable UUID complexId, @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue()))
            throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
        request.setAttribute("patrolRouteActor", authorization.requireAdmin(complexId, bearer));
    }
}
