package co.edu.unicauca.community_service.controller;

import java.util.UUID;
import java.util.List;

import co.edu.unicauca.community_service.dto.request.CreatePqrsRequest;
import co.edu.unicauca.community_service.dto.response.CreatePqrsResponse;
import co.edu.unicauca.community_service.dto.response.PqrsSummaryResponse;
import co.edu.unicauca.community_service.service.PqrsQueryService;
import co.edu.unicauca.community_service.service.PqrsService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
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

    public PqrsController(StrictRequestParser parser, PqrsService service, PqrsQueryService queries) {
        this.parser = parser;
        this.service = service;
        this.queries = queries;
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
    public ResponseEntity<CreatePqrsResponse> detail(@PathVariable UUID complexId,
            @PathVariable UUID pqrsId, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(queries.detail(complexId, pqrsId, jwt.getTokenValue()));
    }
}
