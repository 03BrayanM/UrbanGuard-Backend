package co.edu.unicauca.identity_service.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.edu.unicauca.identity_service.exception.ProfilePhotoException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CloudinaryMediaStorageTest {
    private static final String PUBLIC_ID = "profiles/1/2";

    @Test
    void uploadUsesAuthenticatedNoOverwriteAndMetadataStripping() {
        FakeStorage storage = new FakeStorage();
        var asset = storage.upload(new byte[] {1, 2}, PUBLIC_ID);
        assertThat(asset).isEqualTo(new MediaStorage.Asset("asset-1", PUBLIC_ID, "jpg"));
        assertThat(storage.uploadOptions).containsEntry("resource_type", "image")
                .containsEntry("type", "authenticated")
                .containsEntry("overwrite", false)
                .containsEntry("public_id", PUBLIC_ID)
                .containsEntry("transformation", "fl_force_strip");
    }

    @Test
    void lookupDeleteAndTemporaryAccessKeepAuthenticatedType() {
        FakeStorage storage = new FakeStorage();
        assertThat(storage.find(PUBLIC_ID)).contains(new MediaStorage.Asset("asset-1", PUBLIC_ID, "jpg"));
        assertThat(storage.lookupOptions).containsEntry("type", "authenticated");
        storage.delete(PUBLIC_ID);
        assertThat(storage.deleteOptions).containsEntry("type", "authenticated").containsEntry("invalidate", true);
        Instant expiry = Instant.parse("2026-11-06T12:05:00Z");
        assertThat(storage.temporaryAccess(PUBLIC_ID, "jpg", expiry)).isEqualTo("https://cloudinary.test/signed");
        assertThat(storage.downloadOptions).containsEntry("type", "authenticated")
                .containsEntry("expires_at", expiry.getEpochSecond());
    }

    @Test
    void rejectsInvalidProviderResponseAndMissingConfiguration() {
        FakeStorage storage = new FakeStorage();
        storage.uploadResult = Map.of("public_id", PUBLIC_ID, "type", "upload");
        assertThatThrownBy(() -> storage.upload(new byte[] {1}, PUBLIC_ID))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        CloudinaryMediaStorage missing = new CloudinaryMediaStorage("", "", "");
        assertThatThrownBy(() -> missing.upload(new byte[] {1}, PUBLIC_ID))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void normalizesProviderJpegFormat() {
        FakeStorage storage = new FakeStorage();
        storage.uploadResult = Map.of("asset_id", "asset-1", "public_id", PUBLIC_ID,
                "resource_type", "image", "type", "authenticated", "format", "jpeg",
                "bytes", 100, "width", 2, "height", 3);
        assertThat(storage.upload(new byte[] {1}, PUBLIC_ID).format()).isEqualTo("jpg");
    }

    @Test
    void absentAssetAndInvalidDeletionAreHandledWithoutExposingProviderDetails() {
        FakeStorage storage = new FakeStorage();
        storage.lookupResult = Map.of("resources", List.of());
        assertThat(storage.find(PUBLIC_ID)).isEmpty();
        storage.deleteResult = Map.of("result", "not found");
        storage.delete(PUBLIC_ID);
        storage.deleteResult = Map.of("result", "error");
        assertThatThrownBy(() -> storage.delete(PUBLIC_ID))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void rejectsUnsignedOrUnsupportedTemporaryAccess() {
        FakeStorage storage = new FakeStorage();
        assertThatThrownBy(() -> storage.temporaryAccess(PUBLIC_ID, "gif", Instant.now()))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        storage.downloadUrl = "http://cloudinary.test/unsigned";
        assertThatThrownBy(() -> storage.temporaryAccess(PUBLIC_ID, "jpg", Instant.now()))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    private static class FakeStorage extends CloudinaryMediaStorage {
        Map<String, Object> uploadOptions;
        Map<String, Object> lookupOptions;
        Map<String, Object> deleteOptions;
        Map<String, Object> downloadOptions;
        Map<?, ?> uploadResult = asset();
        Map<?, ?> lookupResult = Map.of("resources", List.of(asset()));
        Map<?, ?> deleteResult = Map.of("result", "ok");
        String downloadUrl = "https://cloudinary.test/signed";

        FakeStorage() { super("cloud", "key", "secret"); }

        @Override Map<?, ?> uploadImage(byte[] image, Map<String, Object> options) {
            uploadOptions = options;
            return uploadResult;
        }

        @Override Map<?, ?> findResource(String publicId, Map<String, Object> options) {
            lookupOptions = options;
            return lookupResult;
        }

        @Override Map<?, ?> destroyImage(String publicId, Map<String, Object> options) {
            deleteOptions = options;
            return deleteResult;
        }

        @Override String privateDownload(String publicId, String format, Map<String, Object> options) {
            downloadOptions = options;
            return downloadUrl;
        }

        private static Map<String, Object> asset() {
            return Map.of("asset_id", "asset-1", "public_id", PUBLIC_ID, "resource_type", "image",
                    "type", "authenticated", "format", "jpg", "bytes", 100, "width", 2, "height", 3);
        }
    }
}
