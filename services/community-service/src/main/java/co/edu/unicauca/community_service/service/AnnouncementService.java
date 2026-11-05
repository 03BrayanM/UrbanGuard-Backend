package co.edu.unicauca.community_service.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.client.MediaStorage;
import co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata;
import co.edu.unicauca.community_service.dto.response.AnnouncementAttachmentResponse;
import co.edu.unicauca.community_service.dto.response.AnnouncementImageAccess;
import co.edu.unicauca.community_service.dto.response.AnnouncementResponse;
import co.edu.unicauca.community_service.entity.Announcement;
import co.edu.unicauca.community_service.entity.AnnouncementAttachment;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.messaging.AnnouncementPublishedPublisher;
import co.edu.unicauca.community_service.repository.AnnouncementAttachmentRepository;
import co.edu.unicauca.community_service.repository.AnnouncementRepository;
import co.edu.unicauca.community_service.repository.AnnouncementSummary;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.validation.AnnouncementAttachmentValidator;
import co.edu.unicauca.community_service.validation.AnnouncementImageValidator;
import co.edu.unicauca.community_service.validation.AnnouncementValidator;

@Service
public class AnnouncementService {

    private static final Logger log = LoggerFactory.getLogger(AnnouncementService.class);
    private static final long IMAGE_ACCESS_MINUTES = 5;

    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final AnnouncementRepository announcements;
    private final AnnouncementAttachmentRepository attachments;
    private final IdentityClient identity;
    private final AnnouncementValidator validator;
    private final AnnouncementAttachmentValidator attachmentValidator;
    private final AnnouncementImageValidator imageValidator;
    private final AnnouncementPublishedPublisher publisher;
    private final MediaStorage media;
    private final TransactionTemplate transaction;

    public AnnouncementService(ResidentialComplexRepository complexes, MembershipRepository memberships,
            AnnouncementRepository announcements, AnnouncementAttachmentRepository attachments,
            IdentityClient identity, AnnouncementValidator validator,
            AnnouncementAttachmentValidator attachmentValidator, AnnouncementImageValidator imageValidator,
            AnnouncementPublishedPublisher publisher, MediaStorage media,
            PlatformTransactionManager transactionManager) {
        this.complexes = complexes;
        this.memberships = memberships;
        this.announcements = announcements;
        this.attachments = attachments;
        this.identity = identity;
        this.validator = validator;
        this.attachmentValidator = attachmentValidator;
        this.imageValidator = imageValidator;
        this.publisher = publisher;
        this.media = media;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public AnnouncementResponse create(UUID complexId, CreateAnnouncementMetadata metadata, MultipartFile attachment,
            String jwt) {
        if (complexes.findById(complexId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado");
        }
        UUID authorId = identity.currentUserId(jwt);
        if (!memberships.existsByUserIdAndComplex_IdAndRole(authorId, complexId, MembershipRole.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "El administrador no tiene alcance sobre el conjunto");
        }
        CreateAnnouncementMetadata valid = validator.validate(metadata);
        AttachmentPayload payload = classify(attachment);
        UUID announcementId = UUID.randomUUID();

        MediaStorage.Asset uploaded = null;
        if (payload.image() != null) {
            String publicId = "announcements/" + complexId + "/" + announcementId;
            uploaded = uploadImage(payload.image().bytes(), publicId);
        }
        MediaStorage.Asset asset = uploaded;
        try {
            return transaction.execute(status -> persist(complexId, authorId, announcementId, valid, payload, asset));
        } catch (RuntimeException ex) {
            if (asset != null) {
                compensate(asset);
            }
            throw ex;
        }
    }

    public AnnouncementResponse update(UUID complexId, UUID announcementId, CreateAnnouncementMetadata metadata,
            MultipartFile attachment, boolean removeAttachment, String jwt) {
        requireAdmin(complexId, jwt);
        CreateAnnouncementMetadata valid = validator.validate(metadata);
        AttachmentPayload payload = classify(attachment);
        MediaStorage.Asset uploaded = null;
        if (payload.image() != null) {
            String publicId = "announcements/" + complexId + "/" + announcementId;
            uploaded = uploadImage(payload.image().bytes(), publicId);
        }
        MediaStorage.Asset asset = uploaded;
        try {
            UpdateResult result = transaction.execute(status -> persistUpdate(complexId, announcementId, valid, payload,
                    asset, removeAttachment));
            if (result.previousPublicId() != null && result.assetChanged()) {
                deleteAsset(result.previousPublicId());
            }
            return result.response();
        } catch (RuntimeException ex) {
            if (asset != null) {
                compensate(asset);
            }
            throw ex;
        }
    }

    public void delete(UUID complexId, UUID announcementId, String jwt) {
        requireAdmin(complexId, jwt);
        String publicId = transaction.execute(status -> {
            Announcement announcement = announcements.findByIdAndComplex_Id(announcementId, complexId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Comunicado no encontrado"));
            AnnouncementAttachment attachment = announcement.getAttachment();
            String currentPublicId = attachment == null ? null : attachment.getPublicId();
            if (attachment != null) {
                announcement.clearAttachment();
                attachments.delete(attachment);
                attachments.flush();
            }
            announcements.delete(announcement);
            return currentPublicId;
        });
        if (publicId != null) {
            deleteAsset(publicId);
        }
    }

    private UpdateResult persistUpdate(UUID complexId, UUID announcementId, CreateAnnouncementMetadata metadata,
            AttachmentPayload payload, MediaStorage.Asset asset, boolean removeAttachment) {
        Announcement announcement = announcements.findByIdAndComplex_Id(announcementId, complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Comunicado no encontrado"));
        AnnouncementAttachment existing = announcement.getAttachment();
        String previousPublicId = existing == null ? null : existing.getPublicId();
        boolean replaceAttachment = payload.image() != null || payload.pdf() != null;
        boolean removeExisting = replaceAttachment || removeAttachment;
        announcement.updateContent(metadata.title(), metadata.body());
        announcement = announcements.save(announcement);
        AnnouncementAttachmentResponse attachmentResponse = null;
        if (removeExisting && existing != null) {
            announcement.clearAttachment();
            attachments.delete(existing);
            attachments.flush();
        }
        if (payload.image() != null && asset != null) {
            String fileName = payload.imageFileName();
            String contentType = imageContentType(payload.image().format());
            AnnouncementAttachment entity = new AnnouncementAttachment(announcement, fileName, contentType,
                    asset.assetId(), asset.publicId(), asset.resourceType(), asset.deliveryType(),
                    asset.format(), asset.bytes(), asset.width(), asset.height());
            entity = attachments.save(entity);
            attachmentResponse = new AnnouncementAttachmentResponse(entity.getFileName(), entity.getContentType(),
                    entity.getSizeBytes(), entity.isImage());
        } else if (payload.pdf() != null) {
            AnnouncementAttachmentValidator.Validated validated = payload.pdf();
            AnnouncementAttachment entity = new AnnouncementAttachment(announcement, validated.fileName(),
                    validated.contentType(), validated.bytes());
            entity = attachments.save(entity);
            attachmentResponse = new AnnouncementAttachmentResponse(entity.getFileName(), entity.getContentType(),
                    entity.getSizeBytes(), entity.isImage());
        } else if (!removeExisting && existing != null) {
            attachmentResponse = new AnnouncementAttachmentResponse(existing.getFileName(),
                    existing.getContentType(), existing.getSizeBytes(), existing.isImage());
        }
        boolean assetChanged = removeExisting && previousPublicId != null
                && (asset == null || !previousPublicId.equals(asset.publicId()));
        return new UpdateResult(new AnnouncementResponse(announcement.getId(), announcement.getTitle(),
                announcement.getBody(), announcement.getPublishedAt(), attachmentResponse), previousPublicId,
                assetChanged);
    }

    private record UpdateResult(AnnouncementResponse response, String previousPublicId, boolean assetChanged) {
    }

    private void requireAdmin(UUID complexId, String jwt) {
        UUID userId = identity.currentUserId(jwt);
        if (!memberships.existsByUserIdAndComplex_IdAndRole(userId, complexId, MembershipRole.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "El administrador no tiene alcance sobre el conjunto");
        }
    }

    private void deleteAsset(String publicId) {
        try {
            media.delete(publicId);
        } catch (RuntimeException cleanupError) {
            log.warn("No se pudo eliminar la imagen de Cloudinary publicId={}", publicId, cleanupError);
        }
    }

    private MediaStorage.Asset uploadImage(byte[] bytes, String publicId) {
        try {
            return media.upload(bytes, publicId);
        } catch (ApiException ex) {
            return media.find(publicId).orElseThrow(() -> ex);
        }
    }

    private AttachmentPayload classify(MultipartFile attachment) {
        if (attachment == null || attachment.isEmpty()) {
            return new AttachmentPayload(null, null, null);
        }
        String declared = attachment.getContentType();
        if (declared != null && declared.toLowerCase(Locale.ROOT).startsWith("image/")) {
            AnnouncementImageValidator.Validated image = imageValidator.validate(attachment);
            return new AttachmentPayload(null, image, imageFileName(attachment.getOriginalFilename(), image.format()));
        }
        AnnouncementAttachmentValidator.Validated validated = attachmentValidator.validate(attachment);
        if (validated != null && isImage(validated.contentType())) {
            AnnouncementImageValidator.Validated image = imageValidator.validate(attachment);
            return new AttachmentPayload(null, image, imageFileName(attachment.getOriginalFilename(), image.format()));
        }
        return new AttachmentPayload(validated, null, null);
    }

    private record AttachmentPayload(AnnouncementAttachmentValidator.Validated pdf,
            AnnouncementImageValidator.Validated image, String imageFileName) {
    }

    private AnnouncementResponse persist(UUID complexId, UUID authorId, UUID announcementId,
            CreateAnnouncementMetadata metadata, AttachmentPayload payload, MediaStorage.Asset asset) {
        ResidentialComplex complex = complexes.findById(complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado"));
        Announcement announcement = new Announcement(announcementId, complex, authorId, metadata.title(),
                metadata.body(), Instant.now());
        announcement = announcements.save(announcement);
        AnnouncementAttachmentResponse attachmentResponse = null;
        if (payload.image() != null && asset != null) {
            String fileName = payload.imageFileName();
            String contentType = imageContentType(payload.image().format());
            AnnouncementAttachment entity = new AnnouncementAttachment(announcement, fileName, contentType,
                    asset.assetId(), asset.publicId(), asset.resourceType(), asset.deliveryType(),
                    asset.format(), asset.bytes(), asset.width(), asset.height());
            entity = attachments.save(entity);
            attachmentResponse = new AnnouncementAttachmentResponse(entity.getFileName(), entity.getContentType(),
                    entity.getSizeBytes(), entity.isImage());
        } else if (payload.pdf() != null) {
            AnnouncementAttachmentValidator.Validated validated = payload.pdf();
            AnnouncementAttachment entity = new AnnouncementAttachment(announcement, validated.fileName(),
                    validated.contentType(), validated.bytes());
            entity = attachments.save(entity);
            attachmentResponse = new AnnouncementAttachmentResponse(entity.getFileName(), entity.getContentType(),
                    entity.getSizeBytes(), entity.isImage());
        }
        List<UUID> residentIds = memberships.findUserIdsByComplex_IdAndRoleAndUserIdNot(complexId, MembershipRole.RESIDENT,
                authorId);
        publisher.publishAfterCommit(complexId, announcement.getId(), announcement.getTitle(), residentIds);
        return new AnnouncementResponse(announcement.getId(), announcement.getTitle(), announcement.getBody(),
                announcement.getPublishedAt(), attachmentResponse);
    }

    private void compensate(MediaStorage.Asset asset) {
        try {
            media.delete(asset.publicId());
        } catch (RuntimeException cleanupError) {
            log.warn("No se pudo eliminar la imagen huérfana de Cloudinary publicId={}", asset.publicId(),
                    cleanupError);
        }
    }

    private boolean isImage(String contentType) {
        return contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("image/");
    }

    private static String imageContentType(String format) {
        if ("png".equals(format)) {
            return "image/png";
        }
        if ("webp".equals(format)) {
            return "image/webp";
        }
        return "image/jpeg";
    }

    private static String imageFileName(String original, String format) {
        String extension = "jpeg".equals(format) ? "jpg" : format;
        if (original == null || original.isBlank()) {
            return "imagen." + extension;
        }
        String name = original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        if (base.isBlank()) {
            base = "imagen";
        }
        return base + "." + extension;
    }

    @Transactional(readOnly = true)
    public List<AnnouncementResponse> list(UUID complexId, String jwt) {
        UUID userId = identity.currentUserId(jwt);
        if (!memberships.findByUserIdAndComplex_Id(userId, complexId).isPresent()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "No pertenece al conjunto");
        }
        List<AnnouncementSummary> list = announcements.findSummariesByComplexId(complexId);
        List<AnnouncementResponse> responses = new ArrayList<>();
        for (AnnouncementSummary row : list) {
            AnnouncementAttachmentResponse attachmentResponse = null;
            if (row.fileName() != null) {
                attachmentResponse = new AnnouncementAttachmentResponse(row.fileName(), row.contentType(),
                        row.sizeBytes() == null ? 0L : row.sizeBytes());
            }
            responses.add(new AnnouncementResponse(row.id(), row.title(), row.body(), row.publishedAt(),
                    attachmentResponse));
        }
        return responses;
    }

    @Transactional(readOnly = true)
    public AnnouncementAttachment download(UUID complexId, UUID announcementId, String jwt) {
        return requireAttachment(complexId, announcementId, jwt);
    }

    @Transactional(readOnly = true)
    public AnnouncementImageAccess imageAccess(UUID complexId, UUID announcementId, String jwt) {
        AnnouncementAttachment attachment = requireAttachment(complexId, announcementId, jwt);
        if (!attachment.isImage()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "El comunicado no tiene imagen");
        }
        Instant expiresAt = Instant.now().plus(IMAGE_ACCESS_MINUTES, ChronoUnit.MINUTES);
        MediaStorage.Asset asset = new MediaStorage.Asset(attachment.getAssetId(), attachment.getPublicId(),
                attachment.getResourceType(), attachment.getDeliveryType(), attachment.getFormat(),
                attachment.getBytes() == null ? attachment.getSizeBytes() : attachment.getBytes(),
                attachment.getWidth() == null ? 0 : attachment.getWidth(),
                attachment.getHeight() == null ? 0 : attachment.getHeight());
        return new AnnouncementImageAccess(media.temporaryAccess(asset, expiresAt), expiresAt);
    }

    private AnnouncementAttachment requireAttachment(UUID complexId, UUID announcementId, String jwt) {
        UUID userId = identity.currentUserId(jwt);
        if (!memberships.findByUserIdAndComplex_Id(userId, complexId).isPresent()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "No pertenece al conjunto");
        }
        Announcement announcement = announcements.findByIdAndComplex_Id(announcementId, complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Comunicado no encontrado"));
        AnnouncementAttachment attachment = announcement.getAttachment();
        if (attachment == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "El comunicado no tiene adjunto");
        }
        return attachment;
    }
}
