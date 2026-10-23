package co.edu.unicauca.security_service.client;

import co.edu.unicauca.security_service.exception.PatrolApiException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CloudinaryMediaStorageTest {
    private static final String ID = "patrol-reports/tenant/report";
    private static final Map<String, Object> RESOURCE = Map.of("asset_id", "asset-1",
            "public_id", ID, "resource_type", "image", "type", "authenticated",
            "format", "png", "bytes", 42, "width", 2, "height", 3);

    private static class Fake extends CloudinaryMediaStorage {
        Map<String, Object> uploadOptions;
        Map<String, Object> lookupOptions;
        Map<String, Object> deleteOptions;
        Map<?, ?> resource = RESOURCE;
        String deleteResult = "ok";
        boolean lookupEmpty;
        Fake() { super("test-cloud", "test-key", "test-secret"); }
        @Override Map<?, ?> uploadImage(byte[] image, Map<String, Object> options) {
            uploadOptions = options;
            return resource;
        }
        @Override Map<?, ?> findResource(String publicId, Map<String, Object> options) {
            lookupOptions = options;
            return Map.of("resources", lookupEmpty ? List.of() : List.of(resource));
        }
        @Override Map<?, ?> destroyImage(String publicId, Map<String, Object> options) {
            deleteOptions = options;
            return Map.of("result", deleteResult);
        }
    }
    @Test void refusesUnconfiguredStorageAndPublicDelivery() {
        var missing = new CloudinaryMediaStorage("", "", "");
        var asset = new MediaStorage.Asset("asset", "patrol-reports/test", "image",
                "authenticated", "png", 10, 2, 2);
        assertThatThrownBy(() -> missing.temporaryAccess(asset, Instant.now().plusSeconds(300)))
                .isInstanceOf(PatrolApiException.class);
        var configured = new CloudinaryMediaStorage("test-cloud", "test-key", "test-secret");
        assertThatThrownBy(() -> configured.temporaryAccess(new MediaStorage.Asset("asset",
                "patrol-reports/test", "image", "upload", "png", 10, 2, 2),
                Instant.now().plusSeconds(300))).isInstanceOf(PatrolApiException.class);
    }

    @Test void generatesExpiringAuthenticatedDownloadWithoutNetwork() {
        var storage = new CloudinaryMediaStorage("test-cloud", "test-key", "test-secret");
        var asset = new MediaStorage.Asset("asset", "patrol-reports/test", "image",
                "authenticated", "png", 10, 2, 2);
        String url = storage.temporaryAccess(asset, Instant.now().plusSeconds(300));
        assertThat(url).contains("test-cloud").contains("patrol-reports%2Ftest")
                .contains("expires_at=").contains("api_key=test-key");
        assertThat(url).doesNotContain("test-secret");
    }

    @Test void uploadLookupAndDeleteUsePrivateSettingsAndRejectUnsafeResource() {
        var storage = new Fake();
        var asset = storage.upload(new byte[]{1, 2}, ID);
        assertThat(asset.assetId()).isEqualTo("asset-1");
        assertThat(storage.uploadOptions).containsEntry("type", "authenticated")
                .containsEntry("overwrite", false).containsEntry("transformation", "fl_force_strip")
                .containsEntry("public_id", ID);
        assertThat(storage.find(ID)).isEqualTo(Optional.of(asset));
        assertThat(storage.lookupOptions).containsEntry("type", "authenticated");
        storage.delete(ID);
        assertThat(storage.deleteOptions).containsEntry("type", "authenticated")
                .containsEntry("invalidate", true);
        storage.lookupEmpty = true;
        assertThat(storage.find(ID)).isEmpty();
        storage.resource = Map.of("asset_id", "asset-1", "public_id", ID,
                "resource_type", "image", "type", "upload", "format", "png",
                "bytes", 42, "width", 2, "height", 3);
        assertThatThrownBy(() -> storage.upload(new byte[]{1}, ID)).isInstanceOf(PatrolApiException.class);
        storage.resource = Map.of("asset_id", "asset-1", "public_id", "other-id",
                "resource_type", "image", "type", "authenticated", "format", "png",
                "bytes", 42, "width", 2, "height", 3);
        assertThatThrownBy(() -> storage.upload(new byte[]{1}, ID)).isInstanceOf(PatrolApiException.class);
        storage.resource = Map.of("asset_id", "asset-1", "public_id", ID,
                "resource_type", "image", "type", "authenticated", "format", "svg",
                "bytes", 42, "width", 2, "height", 3);
        assertThatThrownBy(() -> storage.upload(new byte[]{1}, ID)).isInstanceOf(PatrolApiException.class);
        storage.resource = Map.of("asset_id", "asset-1", "public_id", ID,
                "resource_type", "image", "type", "authenticated", "format", "png",
                "bytes", 42, "width", 0, "height", 3);
        assertThatThrownBy(() -> storage.upload(new byte[]{1}, ID)).isInstanceOf(PatrolApiException.class);
        storage.deleteResult = "failed";
        assertThatThrownBy(() -> storage.delete(ID)).isInstanceOf(PatrolApiException.class);
    }

}
