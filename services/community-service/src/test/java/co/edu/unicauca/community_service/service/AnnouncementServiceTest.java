package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.client.MediaStorage;
import co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata;
import co.edu.unicauca.community_service.dto.response.AnnouncementImageAccess;
import co.edu.unicauca.community_service.dto.response.AnnouncementResponse;
import co.edu.unicauca.community_service.entity.Announcement;
import co.edu.unicauca.community_service.entity.AnnouncementAttachment;
import co.edu.unicauca.community_service.entity.Membership;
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

@ExtendWith(MockitoExtension.class)
class AnnouncementServiceTest {

    @Mock
    ResidentialComplexRepository complexes;
    @Mock
    MembershipRepository memberships;
    @Mock
    AnnouncementRepository announcements;
    @Mock
    AnnouncementAttachmentRepository attachments;
    @Mock
    IdentityClient identity;
    @Mock
    AnnouncementValidator validator;
    @Mock
    AnnouncementAttachmentValidator attachmentValidator;
    @Mock
    AnnouncementImageValidator imageValidator;
    @Mock
    AnnouncementPublishedPublisher publisher;
    @Mock
    MediaStorage media;
    @Mock
    PlatformTransactionManager transactionManager;

    @InjectMocks
    AnnouncementService service;

    @BeforeEach
    void transactions() {
        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any()))
                .thenReturn(new SimpleTransactionStatus());
    }

    @Test
    void createAsAdminPublishesToResidentsExcludingAuthor() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID resident1 = UUID.randomUUID();
        ResidentialComplex complex = new ResidentialComplex(complexId, "C", "D", "X", 10, "ORG-1");
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        when(identity.currentUserId("t")).thenReturn(authorId);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(authorId, complexId, MembershipRole.ADMIN))
                .thenReturn(true);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(memberships.findUserIdsByComplex_IdAndRoleAndUserIdNot(complexId, MembershipRole.RESIDENT, authorId))
                .thenReturn(List.of(resident1));
        when(announcements.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AnnouncementResponse response = service.create(complexId, new CreateAnnouncementMetadata("Aviso", "Cuerpo"),
                null, "t");

        assertThat(response.title()).isEqualTo("Aviso");
        assertThat(response.attachment()).isNull();
        ArgumentCaptor<List<UUID>> captor = ArgumentCaptor.forClass(List.class);
        verify(publisher).publishAfterCommit(eq(complexId), any(), eq("Aviso"), captor.capture());
        assertThat(captor.getValue()).containsExactly(resident1);
    }

    @Test
    void createAsNonAdminForbidden() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ResidentialComplex complex = new ResidentialComplex(complexId, "C", "D", "X", 10, "ORG-1");
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        when(identity.currentUserId("t")).thenReturn(authorId);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(authorId, complexId, MembershipRole.ADMIN))
                .thenReturn(false);
        assertThatThrownBy(() -> service.create(complexId, new CreateAnnouncementMetadata("Aviso", "Cuerpo"), null, "t"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("alcance");
    }

    @Test
    void createWithInvalidAttachmentRejectedByValidator() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ResidentialComplex complex = new ResidentialComplex(complexId, "C", "D", "X", 10, "ORG-1");
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        when(identity.currentUserId("t")).thenReturn(authorId);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(authorId, complexId, MembershipRole.ADMIN))
                .thenReturn(true);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        MockMultipartFile bad = new MockMultipartFile("attachment", "x.txt", "text/plain", "hello".getBytes());
        when(attachmentValidator.validate(bad)).thenThrow(new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "Formato de archivo no permitido"));
        assertThatThrownBy(() -> service.create(complexId, new CreateAnnouncementMetadata("Aviso", "Cuerpo"), bad, "t"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void listForbiddenIfNotMember() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(identity.currentUserId("t")).thenReturn(userId);
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.list(complexId, "t"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("pertenece");
    }

    @Test
    void downloadForbiddenIfNotMember() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(identity.currentUserId("t")).thenReturn(userId);
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.download(complexId, announcementId, "t"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void createWithNoResidentsDoesNotPublish() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ResidentialComplex complex = new ResidentialComplex(complexId, "C", "D", "X", 10, "ORG-1");
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        when(identity.currentUserId("t")).thenReturn(authorId);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(authorId, complexId, MembershipRole.ADMIN))
                .thenReturn(true);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(memberships.findUserIdsByComplex_IdAndRoleAndUserIdNot(complexId, MembershipRole.RESIDENT, authorId))
                .thenReturn(List.of());
        when(announcements.save(any())).thenAnswer(inv -> inv.getArgument(0));
        service.create(complexId, new CreateAnnouncementMetadata("Aviso", "Cuerpo"), null, "t");
        verify(publisher).publishAfterCommit(eq(complexId), any(), eq("Aviso"), eq(List.of()));
    }

    @Test
    void createWithImageUploadsOutsidePersistenceAndStoresReference() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ResidentialComplex complex = new ResidentialComplex(complexId, "C", "D", "X", 10, "ORG-1");
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        when(identity.currentUserId("t")).thenReturn(authorId);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(authorId, complexId, MembershipRole.ADMIN))
                .thenReturn(true);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        var validated = new AnnouncementImageValidator.Validated(png, "abc", "png", 2, 2);
        when(imageValidator.validate(any())).thenReturn(validated);
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-1", "announcements/x", "image",
                "authenticated", "png", 4, 2, 2);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        when(announcements.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(attachments.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(memberships.findUserIdsByComplex_IdAndRoleAndUserIdNot(complexId, MembershipRole.RESIDENT, authorId))
                .thenReturn(List.of());
        MockMultipartFile image = new MockMultipartFile("attachment", "foto.png", "image/png", png);

        AnnouncementResponse response = service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t");

        assertThat(response.attachment()).isNotNull();
        assertThat(response.attachment().hasImage()).isTrue();
        assertThat(response.attachment().contentType()).isEqualTo("image/png");
        verify(media).upload(any(byte[].class), anyString());
    }

    @Test
    void createDeletesCloudinaryAssetWhenPersistenceFails() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ResidentialComplex complex = new ResidentialComplex(complexId, "C", "D", "X", 10, "ORG-1");
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        when(identity.currentUserId("t")).thenReturn(authorId);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(authorId, complexId, MembershipRole.ADMIN))
                .thenReturn(true);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        when(imageValidator.validate(any()))
                .thenReturn(new AnnouncementImageValidator.Validated(png, "abc", "png", 2, 2));
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-1", "announcements/x", "image",
                "authenticated", "png", 4, 2, 2);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        when(announcements.save(any())).thenThrow(new IllegalStateException("boom"));
        MockMultipartFile image = new MockMultipartFile("attachment", "foto.png", "image/png", png);

        assertThatThrownBy(() -> service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t"))
                .isInstanceOf(IllegalStateException.class);

        verify(media).delete("announcements/x");
    }

    @Test
    void createFailsWhenComplexDoesNotExist() {
        UUID complexId = UUID.randomUUID();
        when(complexes.findById(complexId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), null, "t"))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.NOT_FOUND)
                .hasMessageContaining("Conjunto no encontrado");
    }

    @Test
    void createWithDetectedImageWhenDeclaredTypeIsNotImageStoresImage() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        MockMultipartFile image = new MockMultipartFile("attachment", "foto.png", "text/plain", png);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(attachmentValidator.validate(image))
                .thenReturn(new AnnouncementAttachmentValidator.Validated(png, "image/png", "foto.png"));
        when(imageValidator.validate(image))
                .thenReturn(new AnnouncementImageValidator.Validated(png, "hash", "png", 2, 2));
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-1", "announcements/x", "image",
                "authenticated", "png", 4, 2, 2);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        stubPersistence(complexId, authorId);

        AnnouncementResponse response = service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t");

        assertThat(response.attachment()).isNotNull();
        assertThat(response.attachment().contentType()).isEqualTo("image/png");
        assertThat(response.attachment().fileName()).isEqualTo("foto.png");
    }

    @Test
    void createWithWebpImageUsesWebpTypeAndDefaultName() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        byte[] webp = new byte[]{1, 2, 3};
        MockMultipartFile image = new MockMultipartFile("attachment", "C:\\tmp\\", "image/webp", webp);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(imageValidator.validate(image))
                .thenReturn(new AnnouncementImageValidator.Validated(webp, "hash", "webp", 1, 1));
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-1", "announcements/x", "image",
                "authenticated", "webp", 3, 1, 1);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        stubPersistence(complexId, authorId);

        AnnouncementResponse response = service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t");

        assertThat(response.attachment().contentType()).isEqualTo("image/webp");
        assertThat(response.attachment().fileName()).isEqualTo("imagen.webp");
    }

    @Test
    void createWithJpegImageUsesJpgExtension() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        byte[] jpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
        MockMultipartFile image = new MockMultipartFile("attachment", "foto.jpeg", "image/jpeg", jpeg);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(imageValidator.validate(image))
                .thenReturn(new AnnouncementImageValidator.Validated(jpeg, "hash", "jpg", 2, 2));
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-1", "announcements/x", "image",
                "authenticated", "jpg", 3, 2, 2);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        stubPersistence(complexId, authorId);

        AnnouncementResponse response = service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t");

        assertThat(response.attachment().contentType()).isEqualTo("image/jpeg");
        assertThat(response.attachment().fileName()).isEqualTo("foto.jpg");
    }

    @Test
    void createWithPdfPersistsAttachment() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46};
        MockMultipartFile file = new MockMultipartFile("attachment", "doc.pdf", "application/pdf", pdf);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(attachmentValidator.validate(file))
                .thenReturn(new AnnouncementAttachmentValidator.Validated(pdf, "application/pdf", "doc.pdf"));
        stubPersistence(complexId, authorId);

        AnnouncementResponse response = service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), file, "t");

        assertThat(response.attachment()).isNotNull();
        assertThat(response.attachment().contentType()).isEqualTo("application/pdf");
        assertThat(response.attachment().hasImage()).isFalse();
    }

    @Test
    void createUsesExistingImageWhenUploadFails() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        MockMultipartFile image = new MockMultipartFile("attachment", "foto.png", "image/png", png);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(imageValidator.validate(image))
                .thenReturn(new AnnouncementImageValidator.Validated(png, "hash", "png", 2, 2));
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-1", "announcements/x", "image",
                "authenticated", "png", 4, 2, 2);
        when(media.upload(any(byte[].class), anyString()))
                .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "upload failed"));
        when(media.find(anyString())).thenReturn(Optional.of(asset));
        stubPersistence(complexId, authorId);

        AnnouncementResponse response = service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t");

        assertThat(response.attachment()).isNotNull();
        verify(media).find(anyString());
    }

    @Test
    void createFailsWhenUploadAndLookupBothFail() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        MockMultipartFile image = new MockMultipartFile("attachment", "foto.png", "image/png", png);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(imageValidator.validate(image))
                .thenReturn(new AnnouncementImageValidator.Validated(png, "hash", "png", 2, 2));
        when(media.upload(any(byte[].class), anyString()))
                .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "upload failed"));
        when(media.find(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("upload failed");
        verify(media).find(anyString());
    }

    @Test
    void createIgnoresCleanupFailureAfterPersistenceError() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        MockMultipartFile image = new MockMultipartFile("attachment", "foto.png", "image/png", png);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(imageValidator.validate(image))
                .thenReturn(new AnnouncementImageValidator.Validated(png, "hash", "png", 2, 2));
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-1", "announcements/x", "image",
                "authenticated", "png", 4, 2, 2);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        when(announcements.save(any())).thenThrow(new IllegalStateException("boom"));
        org.mockito.Mockito.doThrow(new IllegalStateException("cleanup"))
                .when(media).delete(anyString());

        assertThatThrownBy(() -> service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("boom");
        verify(media).delete(anyString());
    }

    @Test
    void listMapsAttachmentAndDefaultsMissingSize() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant publishedAt = Instant.parse("2026-10-31T12:00:00Z");
        when(identity.currentUserId("t")).thenReturn(userId);
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId))
                .thenReturn(Optional.of(mock(Membership.class)));
        when(announcements.findSummariesByComplexId(complexId)).thenReturn(List.of(
                new AnnouncementSummary(UUID.randomUUID(), "Aviso", "Cuerpo", publishedAt,
                        "a.pdf", "application/pdf", null),
                new AnnouncementSummary(UUID.randomUUID(), "Sin adjunto", "Cuerpo", publishedAt,
                        null, null, null)));

        List<AnnouncementResponse> result = service.list(complexId, "t");

        assertThat(result).hasSize(2);
        assertThat(result.get(0).attachment().fileName()).isEqualTo("a.pdf");
        assertThat(result.get(0).attachment().sizeBytes()).isZero();
        assertThat(result.get(1).attachment()).isNull();
    }

    @Test
    void imageAccessReturnsUrlAndDefaultsMissingDimensions() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        Announcement announcement = mock(Announcement.class);
        AnnouncementAttachment attachment = mock(AnnouncementAttachment.class);
        givenMember(complexId, userId, announcementId, announcement);
        when(announcement.getAttachment()).thenReturn(attachment);
        when(attachment.isImage()).thenReturn(true);
        when(attachment.getAssetId()).thenReturn("asset-1");
        when(attachment.getPublicId()).thenReturn("announcements/x");
        when(attachment.getResourceType()).thenReturn("image");
        when(attachment.getDeliveryType()).thenReturn("authenticated");
        when(attachment.getFormat()).thenReturn("png");
        when(attachment.getBytes()).thenReturn(null);
        when(attachment.getSizeBytes()).thenReturn(42L);
        when(attachment.getWidth()).thenReturn(null);
        when(attachment.getHeight()).thenReturn(null);
        when(media.temporaryAccess(any(), any())).thenReturn("https://cdn.example/image");

        AnnouncementImageAccess access = service.imageAccess(complexId, announcementId, "t");

        assertThat(access.url()).isEqualTo("https://cdn.example/image");
        assertThat(access.expiresAt()).isNotNull();
        ArgumentCaptor<MediaStorage.Asset> captor = ArgumentCaptor.forClass(MediaStorage.Asset.class);
        verify(media).temporaryAccess(captor.capture(), any());
        assertThat(captor.getValue().bytes()).isEqualTo(42L);
        assertThat(captor.getValue().width()).isZero();
        assertThat(captor.getValue().height()).isZero();
    }

    @Test
    void imageAccessRejectsAttachmentWithoutImage() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        Announcement announcement = mock(Announcement.class);
        AnnouncementAttachment attachment = mock(AnnouncementAttachment.class);
        givenMember(complexId, userId, announcementId, announcement);
        when(announcement.getAttachment()).thenReturn(attachment);
        when(attachment.isImage()).thenReturn(false);

        assertThatThrownBy(() -> service.imageAccess(complexId, announcementId, "t"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("no tiene imagen");
    }

    @Test
    void downloadFailsWhenAnnouncementDoesNotExist() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        when(identity.currentUserId("t")).thenReturn(userId);
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId))
                .thenReturn(Optional.of(mock(Membership.class)));
        when(announcements.findByIdAndComplex_Id(announcementId, complexId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.download(complexId, announcementId, "t"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Comunicado no encontrado");
    }

    @Test
    void downloadFailsWhenAnnouncementHasNoAttachment() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        Announcement announcement = mock(Announcement.class);
        givenMember(complexId, userId, announcementId, announcement);
        when(announcement.getAttachment()).thenReturn(null);

        assertThatThrownBy(() -> service.download(complexId, announcementId, "t"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("no tiene adjunto");
    }

    @Test
    void createWithoutUploadDoesNotCompensateWhenPersistenceFails() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(announcements.save(any())).thenThrow(new IllegalStateException("boom"));

        assertThatThrownBy(() -> service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), null, "t"))
                .isInstanceOf(IllegalStateException.class);

        verify(media, never()).delete(anyString());
    }

    @Test
    void createWithUnclassifiedAttachmentPersistsWithoutAttachment() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        MockMultipartFile file = new MockMultipartFile("attachment", "nota.txt", "text/plain", "hola".getBytes());
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(attachmentValidator.validate(file)).thenReturn(null);
        when(announcements.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(memberships.findUserIdsByComplex_IdAndRoleAndUserIdNot(complexId, MembershipRole.RESIDENT, authorId))
                .thenReturn(List.of());

        AnnouncementResponse response = service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), file, "t");

        assertThat(response.attachment()).isNull();
        verify(media, never()).upload(any(byte[].class), anyString());
    }

    @Test
    void createWithBlankImageNameUsesDefaultName() {
        UUID complexId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        givenAdmin(complexId, authorId);
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        MockMultipartFile image = new MockMultipartFile("attachment", "   ", "image/png", png);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(imageValidator.validate(image))
                .thenReturn(new AnnouncementImageValidator.Validated(png, "hash", "png", 2, 2));
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-1", "announcements/x", "image",
                "authenticated", "png", 4, 2, 2);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        stubPersistence(complexId, authorId);

        AnnouncementResponse response = service.create(complexId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, "t");

        assertThat(response.attachment().fileName()).isEqualTo("imagen.png");
    }

    @Test
    void imageAccessUsesStoredBytesAndDimensions() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        Announcement announcement = mock(Announcement.class);
        AnnouncementAttachment attachment = mock(AnnouncementAttachment.class);
        givenMember(complexId, userId, announcementId, announcement);
        when(announcement.getAttachment()).thenReturn(attachment);
        when(attachment.isImage()).thenReturn(true);
        when(attachment.getAssetId()).thenReturn("asset-1");
        when(attachment.getPublicId()).thenReturn("announcements/x");
        when(attachment.getResourceType()).thenReturn("image");
        when(attachment.getDeliveryType()).thenReturn("authenticated");
        when(attachment.getFormat()).thenReturn("png");
        when(attachment.getBytes()).thenReturn(7L);
        when(attachment.getWidth()).thenReturn(10);
        when(attachment.getHeight()).thenReturn(20);
        when(media.temporaryAccess(any(), any())).thenReturn("https://cdn.example/image");

        service.imageAccess(complexId, announcementId, "t");

        ArgumentCaptor<MediaStorage.Asset> captor = ArgumentCaptor.forClass(MediaStorage.Asset.class);
        verify(media).temporaryAccess(captor.capture(), any());
        assertThat(captor.getValue().bytes()).isEqualTo(7L);
        assertThat(captor.getValue().width()).isEqualTo(10);
        assertThat(captor.getValue().height()).isEqualTo(20);
    }

    @Test
    void listKeepsProvidedAttachmentSize() {
        UUID complexId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant publishedAt = Instant.parse("2026-10-31T12:00:00Z");
        when(identity.currentUserId("t")).thenReturn(userId);
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId))
                .thenReturn(Optional.of(mock(Membership.class)));
        when(announcements.findSummariesByComplexId(complexId)).thenReturn(List.of(
                new AnnouncementSummary(UUID.randomUUID(), "Aviso", "Cuerpo", publishedAt,
                        "a.pdf", "application/pdf", 15L)));

        List<AnnouncementResponse> result = service.list(complexId, "t");

        assertThat(result.getFirst().attachment().sizeBytes()).isEqualTo(15L);
    }

    @Test
    void updateAsAdminChangesTitleAndBody() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        givenAdminMembership(complexId, adminId);
        Announcement announcement = mock(Announcement.class);
        when(announcement.getId()).thenReturn(announcementId);
        when(announcement.getTitle()).thenReturn("Nuevo título");
        when(announcement.getBody()).thenReturn("Nuevo cuerpo");
        when(announcement.getPublishedAt()).thenReturn(Instant.parse("2026-10-31T12:00:00Z"));
        when(announcements.findByIdAndComplex_Id(announcementId, complexId)).thenReturn(Optional.of(announcement));
        when(announcements.save(announcement)).thenReturn(announcement);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Nuevo título", "Nuevo cuerpo"));

        AnnouncementResponse response = service.update(complexId, announcementId,
                new CreateAnnouncementMetadata("Nuevo título", "Nuevo cuerpo"), null, false, "t");

        assertThat(response.title()).isEqualTo("Nuevo título");
        assertThat(response.body()).isEqualTo("Nuevo cuerpo");
        assertThat(response.attachment()).isNull();
        verify(announcement).updateContent("Nuevo título", "Nuevo cuerpo");
        verify(media, never()).delete(anyString());
    }

    @Test
    void updateAsNonAdminForbidden() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        when(identity.currentUserId("t")).thenReturn(UUID.randomUUID());
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(any(), eq(complexId), eq(MembershipRole.ADMIN)))
                .thenReturn(false);

        assertThatThrownBy(() -> service.update(complexId, announcementId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), null, false, "t"))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.FORBIDDEN)
                .hasMessageContaining("alcance");
    }

    @Test
    void updateFailsWhenAnnouncementDoesNotExist() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        givenAdminMembership(complexId, UUID.randomUUID());
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(announcements.findByIdAndComplex_Id(announcementId, complexId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(complexId, announcementId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), null, false, "t"))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.NOT_FOUND)
                .hasMessageContaining("Comunicado no encontrado");
    }

    @Test
    void updateReplacesImageAndDeletesPreviousAsset() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        givenAdminMembership(complexId, UUID.randomUUID());
        Announcement announcement = mock(Announcement.class);
        AnnouncementAttachment existing = mock(AnnouncementAttachment.class);
        when(existing.getPublicId()).thenReturn("announcements/old");
        when(announcement.getId()).thenReturn(announcementId);
        when(announcement.getTitle()).thenReturn("Aviso");
        when(announcement.getBody()).thenReturn("Cuerpo");
        when(announcement.getPublishedAt()).thenReturn(Instant.now());
        when(announcement.getAttachment()).thenReturn(existing);
        when(announcements.findByIdAndComplex_Id(announcementId, complexId)).thenReturn(Optional.of(announcement));
        when(announcements.save(announcement)).thenReturn(announcement);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
        when(imageValidator.validate(any()))
                .thenReturn(new AnnouncementImageValidator.Validated(png, "hash", "png", 2, 2));
        MediaStorage.Asset asset = new MediaStorage.Asset("asset-new", "announcements/new", "image",
                "authenticated", "png", 4, 2, 2);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        when(attachments.save(any())).thenAnswer(inv -> inv.getArgument(0));
        MockMultipartFile image = new MockMultipartFile("attachment", "foto.png", "image/png", png);

        AnnouncementResponse response = service.update(complexId, announcementId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), image, false, "t");

        assertThat(response.attachment()).isNotNull();
        verify(attachments).delete(existing);
        verify(attachments).flush();
        verify(media).delete("announcements/old");
    }

    @Test
    void updateRemovesAttachmentAndDeletesPreviousAsset() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        givenAdminMembership(complexId, UUID.randomUUID());
        Announcement announcement = mock(Announcement.class);
        AnnouncementAttachment existing = mock(AnnouncementAttachment.class);
        when(existing.getPublicId()).thenReturn("announcements/old");
        when(announcement.getId()).thenReturn(announcementId);
        when(announcement.getTitle()).thenReturn("Aviso");
        when(announcement.getBody()).thenReturn("Cuerpo");
        when(announcement.getPublishedAt()).thenReturn(Instant.now());
        when(announcement.getAttachment()).thenReturn(existing);
        when(announcements.findByIdAndComplex_Id(announcementId, complexId)).thenReturn(Optional.of(announcement));
        when(announcements.save(announcement)).thenReturn(announcement);
        when(validator.validate(any())).thenReturn(new CreateAnnouncementMetadata("Aviso", "Cuerpo"));

        AnnouncementResponse response = service.update(complexId, announcementId,
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), null, true, "t");

        assertThat(response.attachment()).isNull();
        verify(attachments).delete(existing);
        verify(attachments).flush();
        verify(media).delete("announcements/old");
    }

    @Test
    void deleteAsAdminRemovesAnnouncementAndAsset() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        givenAdminMembership(complexId, UUID.randomUUID());
        Announcement announcement = mock(Announcement.class);
        AnnouncementAttachment attachment = mock(AnnouncementAttachment.class);
        when(attachment.getPublicId()).thenReturn("announcements/old");
        when(announcement.getAttachment()).thenReturn(attachment);
        when(announcements.findByIdAndComplex_Id(announcementId, complexId)).thenReturn(Optional.of(announcement));

        service.delete(complexId, announcementId, "t");

        verify(announcements).delete(announcement);
        verify(media).delete("announcements/old");
    }

    @Test
    void deleteAsNonAdminForbidden() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        when(identity.currentUserId("t")).thenReturn(UUID.randomUUID());
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(any(), eq(complexId), eq(MembershipRole.ADMIN)))
                .thenReturn(false);

        assertThatThrownBy(() -> service.delete(complexId, announcementId, "t"))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.FORBIDDEN);
        verify(announcements, never()).delete(any());
    }

    @Test
    void deleteFailsWhenAnnouncementDoesNotExist() {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        givenAdminMembership(complexId, UUID.randomUUID());
        when(announcements.findByIdAndComplex_Id(announcementId, complexId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(complexId, announcementId, "t"))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.NOT_FOUND);
        verify(media, never()).delete(anyString());
    }

    private void givenAdminMembership(UUID complexId, UUID authorId) {
        when(identity.currentUserId("t")).thenReturn(authorId);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(authorId, complexId, MembershipRole.ADMIN))
                .thenReturn(true);
    }

    private void givenAdmin(UUID complexId, UUID authorId) {
        ResidentialComplex complex = new ResidentialComplex(complexId, "C", "D", "X", 10, "ORG-1");
        when(complexes.findById(complexId)).thenReturn(Optional.of(complex));
        when(identity.currentUserId("t")).thenReturn(authorId);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(authorId, complexId, MembershipRole.ADMIN))
                .thenReturn(true);
    }

    private void givenMember(UUID complexId, UUID userId, UUID announcementId, Announcement announcement) {
        when(identity.currentUserId("t")).thenReturn(userId);
        when(memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId))
                .thenReturn(Optional.of(mock(Membership.class)));
        when(announcements.findByIdAndComplex_Id(announcementId, complexId)).thenReturn(Optional.of(announcement));
    }

    private void stubPersistence(UUID complexId, UUID authorId) {
        when(announcements.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(attachments.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(memberships.findUserIdsByComplex_IdAndRoleAndUserIdNot(complexId, MembershipRole.RESIDENT, authorId))
                .thenReturn(List.of());
    }
}
