package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.request.DeliverPackageRequest;
import co.edu.unicauca.security_service.dto.request.RegisterPackageRequest;
import co.edu.unicauca.security_service.dto.response.PackageView;
import co.edu.unicauca.security_service.service.PackageService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/packages")
public class PackageController {
    private final PackageService service;
    private final CommunityAuthorizationClient authorization;

    public PackageController(PackageService service, CommunityAuthorizationClient authorization) {
        this.service = service;
        this.authorization = authorization;
    }

    @PostMapping
    public ResponseEntity<PackageView> register(@PathVariable UUID complexId,
            @RequestAttribute("packageActor") UUID actor,
            @Valid @RequestBody RegisterPackageRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.register(complexId, actor, request));
    }

    @GetMapping
    public List<PackageView> list(@PathVariable UUID complexId,
            @RequestParam(required = false) String status) {
        return service.list(complexId, status);
    }

    @GetMapping("/{packageId}")
    public PackageView detail(@PathVariable UUID complexId, @PathVariable UUID packageId) {
        return service.detail(complexId, packageId);
    }

    @PostMapping("/{packageId}/deliver")
    public PackageView deliver(@PathVariable UUID complexId, @PathVariable UUID packageId,
            @RequestAttribute("packageActor") UUID actor,
            @Valid @RequestBody DeliverPackageRequest request) {
        return service.deliver(complexId, packageId, actor, request);
    }

    @ModelAttribute
    public void authorize(@PathVariable UUID complexId, @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer,
            @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue())) {
            throw new co.edu.unicauca.security_service.exception.CheckpointApiException(
                    HttpStatus.UNAUTHORIZED, "No autorizado");
        }
        request.setAttribute("packageActor", authorization.requireGuard(complexId, bearer));
    }
}
