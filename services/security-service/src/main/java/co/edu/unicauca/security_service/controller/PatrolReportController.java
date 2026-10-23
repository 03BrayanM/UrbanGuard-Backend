package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.request.CreatePatrolReportRequest;
import co.edu.unicauca.security_service.entity.PatrolReport;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.service.PatrolReportService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.ServletException;
import jakarta.validation.Valid;
import java.net.URI;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequestMapping("/api/complexes/{complexId}/patrol-reports")
public class PatrolReportController {
    private final CommunityAuthorizationClient authorization;
    private final PatrolReportService reports;

    public PatrolReportController(CommunityAuthorizationClient authorization, PatrolReportService reports) {
        this.authorization = authorization;
        this.reports = reports;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<PatrolReport.View> create(@PathVariable UUID complexId,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer, @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestPart("metadata") CreatePatrolReportRequest metadata,
            @RequestPart(value = "image", required = false) MultipartFile image,
            HttpServletRequest request) throws IOException, ServletException {
        UUID guard = authorization.requireGuard(complexId, verifiedBearer(jwt, bearer));
        exactParts(request);
        PatrolReport.View value = reports.create(complexId, guard, metadata, image, key);
        return ResponseEntity.created(URI.create("/api/complexes/" + complexId + "/patrol-reports/"
                + value.reportId())).body(value);
    }

    @GetMapping("/mine")
    public List<PatrolReport.View> mine(@PathVariable UUID complexId,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer, @AuthenticationPrincipal Jwt jwt,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        UUID guard = authorization.requireGuard(complexId, verifiedBearer(jwt, bearer));
        return reports.mine(complexId, guard, from, to);
    }

    @GetMapping
    public List<PatrolReport.View> all(@PathVariable UUID complexId,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer, @AuthenticationPrincipal Jwt jwt,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID executionId) {
        authorization.requireAdmin(complexId, verifiedBearer(jwt, bearer));
        return reports.all(complexId, executionId, from, to);
    }

    @GetMapping("/{reportId}")
    public PatrolReport.View detail(@PathVariable UUID complexId, @PathVariable UUID reportId,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer, @AuthenticationPrincipal Jwt jwt) {
        Actor actor = actor(complexId, verifiedBearer(jwt, bearer));
        return reports.detail(complexId, reportId, actor.id(), actor.admin());
    }

    @GetMapping("/{reportId}/image-access")
    public PatrolReport.ImageAccess imageAccess(@PathVariable UUID complexId, @PathVariable UUID reportId,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String bearer, @AuthenticationPrincipal Jwt jwt) {
        Actor actor = actor(complexId, verifiedBearer(jwt, bearer));
        return reports.imageAccess(complexId, reportId, actor.id(), actor.admin());
    }

    private Actor actor(UUID complexId, String bearer) {
        try {
            return new Actor(authorization.requireAdmin(complexId, bearer), true);
        } catch (CheckpointApiException ex) {
            if (ex.status() != HttpStatus.FORBIDDEN) throw ex;
            return new Actor(authorization.requireGuard(complexId, bearer), false);
        }
    }

    private String verifiedBearer(Jwt jwt, String bearer) {
        if (jwt == null || bearer == null || !bearer.equals("Bearer " + jwt.getTokenValue()))
            throw new CheckpointApiException(HttpStatus.UNAUTHORIZED, "No autorizado");
        return bearer;
    }

    private void exactParts(HttpServletRequest request) throws IOException, ServletException {
        MultipartHttpServletRequest multipart = org.springframework.web.util.WebUtils.getNativeRequest(
                request, MultipartHttpServletRequest.class);
        if (multipart == null) throw invalidParts();
        var parts = multipart.getParts();
        if (!parts.isEmpty()) {
            if (parts.size() != 2 || parts.stream().filter(p -> p.getName().equals("image")).count() != 1
                    || parts.stream().filter(p -> p.getName().equals("metadata")
                            && isJson(p.getContentType())).count() != 1)
                throw invalidParts();
            return;
        }
        // MockMultipartFile-backed requests in MockMvc do not expose Servlet Parts.
        if (multipart.getMultiFileMap().values().stream().mapToInt(List::size).sum() != 2
                || multipart.getFiles("image").size() != 1
                || multipart.getFiles("metadata").size() != 1
                || !isJson(multipart.getFiles("metadata").getFirst().getContentType()))
            throw invalidParts();
    }

    private PatrolApiException invalidParts() {
        return new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_REPORT",
                "Se requiere metadata JSON y exactamente una imagen");
    }

    private boolean isJson(String type) {
        try { return type != null && MediaType.parseMediaType(type).isCompatibleWith(MediaType.APPLICATION_JSON); }
        catch (IllegalArgumentException ex) { return false; }
    }

    private record Actor(UUID id, boolean admin) { }
}
