package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.edu.unicauca.identity_service.client.MediaStorage;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.exception.ProfilePhotoException;
import co.edu.unicauca.identity_service.repository.UserRepository;
import co.edu.unicauca.identity_service.validation.ProfilePhotoImageValidator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ProfilePhotoServiceTest {
    @Mock UserService users;
    @Mock UserRepository repository;
    @Mock MediaStorage media;
    @Mock ProfilePhotoImageValidator images;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-06T12:00:00Z"), ZoneOffset.UTC);
    private final Usuario user = Usuario.of("auth0|owner", "owner@example.com", "Ana", "Pérez", null);
    private final MockMultipartFile file = new MockMultipartFile("image", "photo.jpg", "image/jpeg", new byte[] {1});
    private ProfilePhotoService service;

    @BeforeEach
    void setUp() {
        service = new ProfilePhotoService(users, repository, media, images, clock);
        when(users.resolveAuthenticatedSubject("auth0|owner")).thenReturn(user.getPublicId());
        when(repository.findByPublicId(user.getPublicId())).thenReturn(Optional.of(user));
    }

    @Test
    void getWithoutPhotoReturnsExplicitAbsenceWithoutProviderCall() {
        var profile = service.getProfile("auth0|owner");
        assertThat(profile.id()).isEqualTo(user.getPublicId());
        assertThat(profile.name()).isEqualTo("Ana Pérez");
        assertThat(profile.profilePhotoUrl()).isNull();
        assertThat(profile.profilePhotoExpiresAt()).isNull();
        verify(media, never()).temporaryAccess(anyString(), anyString(), any());
    }

    @Test
    void getWithPhotoSignsCurrentAsset() {
        existingPhoto();
        when(media.temporaryAccess(eq("profiles/old"), eq("jpg"), any()))
                .thenReturn("https://cloudinary.test/old");
        var profile = service.getProfile("auth0|owner");
        assertThat(profile.profilePhotoUrl()).isEqualTo("https://cloudinary.test/old");
        assertThat(profile.profilePhotoExpiresAt()).isEqualTo(Instant.parse("2026-11-06T12:05:00Z"));
    }

    @Test
    void firstPhotoUploadsThenCommitsAndReturnsUrl() {
        successfulUpload();
        when(repository.replaceProfilePhoto(eq(user.getPublicId()), eq(0L), eq("asset-new"),
                anyString(), eq("jpg"), any())).thenReturn(1);
        var result = service.replacePhoto("auth0|owner", file);
        assertThat(result.profilePhotoUrl()).isEqualTo("https://cloudinary.test/new");
        assertThat(result.profilePhotoExpiresAt()).isEqualTo(Instant.parse("2026-11-06T12:05:00Z"));
        verify(media, never()).delete(anyString());
        InOrder order = inOrder(images, media, repository);
        order.verify(images).validate(file);
        order.verify(media).upload(any(byte[].class), anyString());
        order.verify(repository).replaceProfilePhoto(eq(user.getPublicId()), eq(0L), eq("asset-new"),
                anyString(), eq("jpg"), any());
    }

    @Test
    void replacementDeletesOldOnlyAfterNewReferenceCommits() {
        existingPhoto();
        successfulUpload();
        when(repository.replaceProfilePhoto(eq(user.getPublicId()), eq(7L), eq("asset-new"),
                anyString(), eq("jpg"), any())).thenReturn(1);
        service.replacePhoto("auth0|owner", file);
        InOrder order = inOrder(repository, media);
        order.verify(repository).replaceProfilePhoto(eq(user.getPublicId()), eq(7L), eq("asset-new"),
                anyString(), eq("jpg"), any());
        order.verify(media).delete("profiles/old");
    }

    @Test
    void uploadFailureKeepsOldPhotoAndDoesNotWrite() {
        existingPhoto();
        validated();
        when(media.upload(any(byte[].class), anyString()))
                .thenThrow(new ProfilePhotoException(HttpStatus.BAD_GATEWAY, "Proveedor no disponible"));
        when(media.find(anyString())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.replacePhoto("auth0|owner", file))
                .isInstanceOf(ProfilePhotoException.class);
        verify(repository, never()).replaceProfilePhoto(any(), anyLong(), anyString(), anyString(), anyString(), any());
        verify(media, never()).delete("profiles/old");
    }

    @Test
    void databaseFailureCompensatesOnlyNewAsset() {
        existingPhoto();
        successfulUpload();
        when(repository.replaceProfilePhoto(eq(user.getPublicId()), eq(7L), eq("asset-new"),
                anyString(), eq("jpg"), any())).thenThrow(new IllegalStateException("database failed"));
        assertThatThrownBy(() -> service.replacePhoto("auth0|owner", file))
                .isInstanceOf(IllegalStateException.class);
        verify(media).delete(argThat(id -> id.startsWith("profiles/" + user.getPublicId() + "/")));
        verify(media, never()).delete("profiles/old");
    }

    @Test
    void lostRaceCompensatesOnlyLoserAssetAndReturnsConflict() {
        existingPhoto();
        successfulUpload();
        when(repository.replaceProfilePhoto(eq(user.getPublicId()), eq(7L), eq("asset-new"),
                anyString(), eq("jpg"), any())).thenReturn(0);
        assertThatThrownBy(() -> service.replacePhoto("auth0|owner", file))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(media).delete(argThat(id -> id.startsWith("profiles/" + user.getPublicId() + "/")));
        verify(media, never()).delete("profiles/old");
    }

    @Test
    void failedCompensationPreservesConflictAndWinnerAsset() {
        existingPhoto();
        successfulUpload();
        when(repository.replaceProfilePhoto(eq(user.getPublicId()), eq(7L), eq("asset-new"),
                anyString(), eq("jpg"), any())).thenReturn(0);
        org.mockito.Mockito.doThrow(new IllegalStateException("delete failed"))
                .when(media).delete(argThat(id -> id.startsWith("profiles/" + user.getPublicId() + "/")));
        assertThatThrownBy(() -> service.replacePhoto("auth0|owner", file))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(media, never()).delete("profiles/old");
    }

    @Test
    void failureDeletingOldAssetDoesNotUndoCommittedPhoto() {
        existingPhoto();
        successfulUpload();
        when(repository.replaceProfilePhoto(eq(user.getPublicId()), eq(7L), eq("asset-new"),
                anyString(), eq("jpg"), any())).thenReturn(1);
        org.mockito.Mockito.doThrow(new IllegalStateException("delete failed"))
                .when(media).delete("profiles/old");
        assertThat(service.replacePhoto("auth0|owner", file).profilePhotoUrl())
                .isEqualTo("https://cloudinary.test/new");
    }

    @Test
    void unsignedUrlFailureCleansNewAssetBeforeDatabaseWrite() {
        validated();
        when(media.upload(any(byte[].class), anyString())).thenAnswer(invocation ->
                new MediaStorage.Asset("asset-new", invocation.getArgument(1), "jpg"));
        when(media.temporaryAccess(anyString(), eq("jpg"), any()))
                .thenThrow(new ProfilePhotoException(HttpStatus.BAD_GATEWAY, "No signed URL"));
        assertThatThrownBy(() -> service.replacePhoto("auth0|owner", file))
                .isInstanceOf(ProfilePhotoException.class);
        verify(media).delete(argThat(id -> id.startsWith("profiles/" + user.getPublicId() + "/")));
        verify(repository, never()).replaceProfilePhoto(any(), anyLong(), anyString(), anyString(), anyString(), any());
    }

    private void existingPhoto() {
        ReflectionTestUtils.setField(user, "profilePhotoAssetId", "asset-old");
        ReflectionTestUtils.setField(user, "profilePhotoPublicId", "profiles/old");
        ReflectionTestUtils.setField(user, "profilePhotoFormat", "jpg");
        ReflectionTestUtils.setField(user, "profilePhotoRevision", 7L);
    }

    private void validated() {
        when(images.validate(file)).thenReturn(new ProfilePhotoImageValidator.Validated(new byte[] {1, 2}, "jpg"));
    }

    private void successfulUpload() {
        validated();
        when(media.upload(any(byte[].class), anyString())).thenAnswer(invocation ->
                new MediaStorage.Asset("asset-new", invocation.getArgument(1), "jpg"));
        when(media.temporaryAccess(anyString(), eq("jpg"), any()))
                .thenReturn("https://cloudinary.test/new");
    }
}
