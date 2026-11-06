package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.response.PackageMetricsResponse;
import co.edu.unicauca.security_service.service.PackageMetricsService;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/packages")
public class PackageMetricsController {
    private final PackageMetricsService service;
    private final CommunityAuthorizationClient authorization;

    public PackageMetricsController(PackageMetricsService service, CommunityAuthorizationClient authorization) {
        this.service = service;
        this.authorization = authorization;
    }

    @GetMapping("/metrics")
    public PackageMetricsResponse metrics(
            @PathVariable UUID complexId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue())) {
            throw new co.edu.unicauca.security_service.exception.CheckpointApiException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED, "No autorizado");
        }
        authorization.requireAdmin(complexId, bearer);
        return service.metrics(complexId, from, to);
    }
}
