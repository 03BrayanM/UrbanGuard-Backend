package co.edu.unicauca.identity_service.service;

import co.edu.unicauca.identity_service.client.MediaStorage;
import co.edu.unicauca.identity_service.dto.OwnProfileResponse;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.exception.ProfilePhotoException;
import co.edu.unicauca.identity_service.repository.UserRepository;
import co.edu.unicauca.identity_service.validation.ProfilePhotoImageValidator;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ProfilePhotoService {
    private static final Logger log = LoggerFactory.getLogger(ProfilePhotoService.class);
    private final UserService users;
    private final UserRepository repository;
    private final MediaStorage media;
    private final ProfilePhotoImageValidator images;
    private final Clock clock;

    public ProfilePhotoService(UserService users, UserRepository repository, MediaStorage media,
            ProfilePhotoImageValidator images, Clock clock) {
        this.users = users;
        this.repository = repository;
        this.media = media;
        this.images = images;
        this.clock = clock;
    }

    public OwnProfileResponse getProfile(String subject) {
        return response(activeUser(subject));
    }

    public OwnProfileResponse replacePhoto(String subject, MultipartFile image) {
        Usuario user = activeUser(subject);
        ProfilePhotoImageValidator.Validated validated = images.validate(image);
        String newPublicId = "profiles/" + user.getPublicId() + "/" + UUID.randomUUID();
        MediaStorage.Asset uploaded;
        try {
            uploaded = media.upload(validated.bytes(), newPublicId);
        } catch (RuntimeException ex) {
            cleanupUncertainUpload(newPublicId);
            throw ex;
        }

        Instant expiresAt = clock.instant().plus(5, ChronoUnit.MINUTES);
        String url;
        try {
            if (uploaded == null || !newPublicId.equals(uploaded.publicId())
                    || uploaded.assetId() == null || uploaded.assetId().isBlank()
                    || !validated.format().equals(uploaded.format()))
                throw new ProfilePhotoException(HttpStatus.BAD_GATEWAY, "Formato de imagen no disponible");
            url = media.temporaryAccess(uploaded.publicId(), uploaded.format(), expiresAt);
        } catch (RuntimeException ex) {
            cleanup(newPublicId);
            throw ex;
        }

        int changed;
        try {
            changed = repository.replaceProfilePhoto(user.getPublicId(), user.getProfilePhotoRevision(),
                    uploaded.assetId(), uploaded.publicId(), uploaded.format(), clock.instant());
        } catch (RuntimeException ex) {
            cleanup(newPublicId);
            throw ex;
        }
        if (changed != 1) {
            cleanup(newPublicId);
            throw new ProfilePhotoException(HttpStatus.CONFLICT, "La foto cambió durante la actualización");
        }

        if (user.getProfilePhotoPublicId() != null) cleanup(user.getProfilePhotoPublicId());
        return new OwnProfileResponse(user.getPublicId(), name(user), url, expiresAt);
    }

    private Usuario activeUser(String subject) {
        UUID id = users.resolveAuthenticatedSubject(subject);
        return repository.findByPublicId(id).filter(Usuario::isActivo)
                .orElseThrow(() -> new AccessDeniedException("Cuenta de usuario inactiva"));
    }

    private OwnProfileResponse response(Usuario user) {
        if (user.getProfilePhotoPublicId() == null)
            return new OwnProfileResponse(user.getPublicId(), name(user), null, null);
        Instant expiresAt = clock.instant().plus(5, ChronoUnit.MINUTES);
        String url = media.temporaryAccess(user.getProfilePhotoPublicId(), user.getProfilePhotoFormat(), expiresAt);
        return new OwnProfileResponse(user.getPublicId(), name(user), url, expiresAt);
    }

    private static String name(Usuario user) {
        String first = user.getNombres() == null ? "" : user.getNombres().trim();
        String last = user.getApellidos() == null ? "" : user.getApellidos().trim();
        String combined = (first + " " + last).trim();
        return combined.isEmpty() ? null : combined;
    }

    private void cleanupUncertainUpload(String publicId) {
        try {
            if (media.find(publicId).isPresent()) cleanup(publicId);
        } catch (RuntimeException ex) {
            log.warn("No se pudo comprobar el asset de foto tras un upload incierto: publicId={}", publicId);
        }
    }

    private void cleanup(String publicId) {
        try {
            media.delete(publicId);
        } catch (RuntimeException ex) {
            log.warn("Quedó pendiente eliminar asset de foto: publicId={}", publicId);
        }
    }
}
