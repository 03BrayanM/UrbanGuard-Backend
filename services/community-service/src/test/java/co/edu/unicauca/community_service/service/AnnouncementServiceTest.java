package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.client.MediaStorage;
import co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata;
import co.edu.unicauca.community_service.dto.response.AnnouncementResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.messaging.AnnouncementPublishedPublisher;
import co.edu.unicauca.community_service.repository.AnnouncementAttachmentRepository;
import co.edu.unicauca.community_service.repository.AnnouncementRepository;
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
        when(memberships.existsByUserIdAndComplex_IdAndRole(authorId, complexId, MembershipRole.ADMIN))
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
        when(memberships.existsByUserIdAndComplex_IdAndRole(authorId, complexId, MembershipRole.ADMIN))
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
        when(memberships.existsByUserIdAndComplex_IdAndRole(authorId, complexId, MembershipRole.ADMIN))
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
        when(memberships.findByUserIdAndComplex_Id(userId, complexId)).thenReturn(Optional.empty());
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
        when(memberships.findByUserIdAndComplex_Id(userId, complexId)).thenReturn(Optional.empty());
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
        when(memberships.existsByUserIdAndComplex_IdAndRole(authorId, complexId, MembershipRole.ADMIN))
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
        when(memberships.existsByUserIdAndComplex_IdAndRole(authorId, complexId, MembershipRole.ADMIN))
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
        when(memberships.existsByUserIdAndComplex_IdAndRole(authorId, complexId, MembershipRole.ADMIN))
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
}
