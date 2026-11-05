package co.edu.unicauca.community_service.controller;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata;
import co.edu.unicauca.community_service.dto.response.AnnouncementImageAccess;
import co.edu.unicauca.community_service.dto.response.AnnouncementResponse;
import co.edu.unicauca.community_service.entity.AnnouncementAttachment;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.service.AnnouncementService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;

@RestController
@RequestMapping("/api/complexes/{complexId}/announcements")
public class AnnouncementController {

    private final AnnouncementService service;
    private final StrictRequestParser parser;

    public AnnouncementController(AnnouncementService service, StrictRequestParser parser) {
        this.service = service;
        this.parser = parser;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AnnouncementResponse create(@PathVariable UUID complexId,
            @RequestPart(value = "metadata", required = false) String metadataJson,
            @RequestPart(value = "attachment", required = false) MultipartFile attachment,
            @AuthenticationPrincipal Jwt jwt) {
        if (metadataJson == null || metadataJson.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "El campo metadata es obligatorio y no puede estar vacío");
        }
        CreateAnnouncementMetadata metadata = parser.parse(metadataJson, CreateAnnouncementMetadata.class);
        return service.create(complexId, metadata, attachment, jwt.getTokenValue());
    }

    @PutMapping(value = "/{announcementId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AnnouncementResponse update(@PathVariable UUID complexId, @PathVariable UUID announcementId,
            @RequestPart(value = "metadata", required = false) String metadataJson,
            @RequestPart(value = "attachment", required = false) MultipartFile attachment,
            @RequestParam(value = "removeAttachment", defaultValue = "false") boolean removeAttachment,
            @AuthenticationPrincipal Jwt jwt) {
        if (metadataJson == null || metadataJson.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "El campo metadata es obligatorio y no puede estar vacío");
        }
        CreateAnnouncementMetadata metadata = parser.parse(metadataJson, CreateAnnouncementMetadata.class);
        return service.update(complexId, announcementId, metadata, attachment, removeAttachment, jwt.getTokenValue());
    }

    @DeleteMapping("/{announcementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID complexId, @PathVariable UUID announcementId,
            @AuthenticationPrincipal Jwt jwt) {
        service.delete(complexId, announcementId, jwt.getTokenValue());
    }

    @GetMapping
    public List<AnnouncementResponse> list(@PathVariable UUID complexId, @AuthenticationPrincipal Jwt jwt) {
        return service.list(complexId, jwt.getTokenValue());
    }

    @GetMapping("/{announcementId}/image-access")
    public AnnouncementImageAccess imageAccess(@PathVariable UUID complexId, @PathVariable UUID announcementId,
            @AuthenticationPrincipal Jwt jwt) {
        return service.imageAccess(complexId, announcementId, jwt.getTokenValue());
    }

    @GetMapping("/{announcementId}/attachment")
    public ResponseEntity<?> download(@PathVariable UUID complexId, @PathVariable UUID announcementId,
            @AuthenticationPrincipal Jwt jwt) {
        AnnouncementAttachment attachment = service.download(complexId, announcementId, jwt.getTokenValue());
        if (attachment.getContent() == null) {
            AnnouncementImageAccess access = service.imageAccess(complexId, announcementId, jwt.getTokenValue());
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(access.url())).build();
        }
        String contentType = attachment.getContentType();
        if (contentType == null || contentType.isBlank()) {
            contentType = "application/octet-stream";
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        headers.add("X-Content-Type-Options", "nosniff");
        headers.setCacheControl("private, no-store");
        String filename = attachment.getFileName();
        if (filename == null || filename.isBlank()) {
            filename = "archivo";
        }
        if (contentType.equals("application/pdf")) {
            headers.setContentDispositionFormData("attachment", filename);
        } else if (contentType.startsWith("image/")) {
            headers.setContentDispositionFormData("inline", filename);
        } else {
            headers.setContentDispositionFormData("attachment", filename);
        }
        return ResponseEntity.ok().headers(headers).body(attachment.getContent());
    }
}
