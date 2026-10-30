package co.edu.unicauca.community_service.controller;

import java.util.UUID;
import java.util.List;

import co.edu.unicauca.community_service.dto.request.CreatePqrsRequest;
import co.edu.unicauca.community_service.dto.request.UpdatePqrsStatusRequest;
import co.edu.unicauca.community_service.dto.response.CreatePqrsResponse;
import co.edu.unicauca.community_service.dto.response.PqrsAdminDetailResponse;
import co.edu.unicauca.community_service.dto.response.PqrsAdminSummaryResponse;
import co.edu.unicauca.community_service.dto.response.PqrsResidentDetailResponse;
import co.edu.unicauca.community_service.dto.response.PqrsSummaryResponse;
import co.edu.unicauca.community_service.service.PqrsAdminQueryService;
import co.edu.unicauca.community_service.service.PqrsQueryService;
import co.edu.unicauca.community_service.service.PqrsService;
import co.edu.unicauca.community_service.service.PqrsStatusUpdateService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/pqrs")
public class PqrsController {
    private final StrictRequestParser parser;
    private final PqrsService service;
    private final PqrsQueryService queries;
    private final PqrsAdminQueryService adminQueries;
    private final PqrsStatusUpdateService statusUpdates;

    public PqrsController(StrictRequestParser parser, PqrsService service,
            PqrsQueryService queries, PqrsAdminQueryService adminQueries,
            PqrsStatusUpdateService statusUpdates) {
        this.parser = parser;
        this.service = service;
        this.queries = queries;
        this.adminQueries = adminQueries;
        this.statusUpdates = statusUpdates;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CreatePqrsResponse> create(@PathVariable UUID complexId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody String json, @AuthenticationPrincipal Jwt jwt) {
        CreatePqrsRequest body = parser.parse(json, CreatePqrsRequest.class);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(service.create(complexId, key, body, jwt.getTokenValue()));
    }

    @GetMapping("/mine")
    public ResponseEntity<List<PqrsSummaryResponse>> mine(@PathVariable UUID complexId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(queries.list(complexId, status, type, jwt.getTokenValue()));
    }

    @GetMapping("/{pqrsId}")
    public ResponseEntity<PqrsResidentDetailResponse> detail(@PathVariable UUID complexId,
            @PathVariable UUID pqrsId, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(queries.detail(complexId, pqrsId, jwt.getTokenValue()));
    }

    // ── Gestión administrativa (solo ADMIN del conjunto) ──────────────────

    /** Bandeja de PQRS recibidas. */
    @GetMapping
    public ResponseEntity<List<PqrsAdminSummaryResponse>> received(@PathVariable UUID complexId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(adminQueries.list(complexId, status, type, jwt.getTokenValue()));
    }

    /** Detalle administrativo con historial de estados. */
    @GetMapping("/{pqrsId}/admin")
    public ResponseEntity<PqrsAdminDetailResponse> adminDetail(@PathVariable UUID complexId,
            @PathVariable UUID pqrsId, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(adminQueries.detail(complexId, pqrsId, jwt.getTokenValue()));
    }

    /** Cambia el estado y registra la respuesta administrativa. */
    @PatchMapping(path = "/{pqrsId}/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PqrsAdminDetailResponse> updateStatus(@PathVariable UUID complexId,
            @PathVariable UUID pqrsId, @RequestBody String json,
            @AuthenticationPrincipal Jwt jwt) {
        UpdatePqrsStatusRequest body = parser.parse(json, UpdatePqrsStatusRequest.class);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(statusUpdates.update(complexId, pqrsId, body, jwt.getTokenValue()));
    }
}
