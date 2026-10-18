package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.service.CheckpointStore;
import co.edu.unicauca.security_service.dto.response.CheckpointView;
import co.edu.unicauca.security_service.dto.request.CreateCheckpointRequest;
import co.edu.unicauca.security_service.dto.request.PatchCheckpointRequest;
import co.edu.unicauca.security_service.dto.request.ReplaceCheckpointTagRequest;
import co.edu.unicauca.security_service.validation.StrictRequestValue;
import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.service.UidNormalizer;

import java.net.URI;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/checkpoints")
public class CheckpointController {
    private final CommunityAuthorizationClient authorization;
    private final CheckpointStore store;
    private final UidNormalizer uids;

    public CheckpointController(CommunityAuthorizationClient authorization, CheckpointStore store,
            UidNormalizer uids) {
        this.authorization = authorization;
        this.store = store;
        this.uids = uids;
    }

    @PostMapping
    public ResponseEntity<CheckpointView> create(@PathVariable UUID complexId,
            @RequestAttribute("checkpointActor") UUID actor, @Valid @RequestBody CreateCheckpointRequest request) {
        String uid = uids.normalize(request.getUid());
        var result = store.create(complexId, request.getName(), request.getDescription(), request.getLocation(), uid, actor);
        return ResponseEntity.created(URI.create("/api/complexes/" + complexId + "/checkpoints/" + result.checkpointId()))
                .body(result);
    }

    @GetMapping
    public Object list(@PathVariable UUID complexId, @RequestParam(required = false) String active) {
        if (active != null && !active.equals("true") && !active.equals("false")) throw StrictRequestValue.bad();
        return store.list(complexId, active == null ? null : Boolean.valueOf(active));
    }

    @GetMapping("/{checkpointId}")
    public Object detail(@PathVariable UUID complexId, @PathVariable UUID checkpointId) {
        return store.detail(complexId, checkpointId);
    }

    @PatchMapping("/{checkpointId}")
    public Object patch(@PathVariable UUID complexId, @PathVariable UUID checkpointId,
            @Valid @RequestBody PatchCheckpointRequest request) {
        return store.patch(complexId, checkpointId, request.hasName(), request.getName(),
                request.hasDescription(), request.getDescription(), request.hasLocation(), request.getLocation(),
                request.hasActive(), request.getActive());
    }

    @PostMapping("/{checkpointId}/tag-assignments")
    public ResponseEntity<CheckpointView> replace(@PathVariable UUID complexId,
            @PathVariable UUID checkpointId, @RequestAttribute("checkpointActor") UUID actor,
            @Valid @RequestBody ReplaceCheckpointTagRequest request) {
        String uid = uids.normalize(request.getUid());
        return ResponseEntity.status(HttpStatus.CREATED).body(store.replace(complexId, checkpointId, uid, actor));
    }

    // Model methods run before @RequestBody binding, preserving authorization before body errors.
    @ModelAttribute
    public void authorize(@PathVariable UUID complexId, @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue()))
            throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
        request.setAttribute("checkpointActor", authorization.requireAdmin(complexId, bearer));
    }

}
