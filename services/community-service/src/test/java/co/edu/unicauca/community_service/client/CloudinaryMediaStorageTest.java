package co.edu.unicauca.community_service.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import co.edu.unicauca.community_service.exception.ApiException;

class CloudinaryMediaStorageTest {
    private static final String ID = "announcements/tenant/item";
    private static final Map<String, Object> RESOURCE = Map.of("asset_id", "asset-1",
            "public_id", ID, "resource_type", "image", "type", "authenticated",
            "format", "png", "bytes", 42, "width", 2, "height", 3);

    private static Map<String, Object> resourceWith(String key, Object value) {
        Map<String, Object> copy = new HashMap<>(RESOURCE);
        copy.put(key, value);
        return copy;
    }

    private static Map<String, Object> resourceWithout(String key) {
        Map<String, Object> copy = new HashMap<>(RESOURCE);
        copy.remove(key);
        return copy;
    }

    private static class Fake extends CloudinaryMediaStorage {
        Map<String, Object> uploadOptions;
        Map<String, Object> lookupOptions;
        Map<String, Object> deleteOptions;
        Map<?, ?> resource = RESOURCE;
        String deleteResult = "ok";
        boolean lookupEmpty;
        boolean lookupNotList;
        boolean lookupNonMap;
        boolean lookupThrows;
        boolean uploadThrows;
        boolean deleteThrows;
        boolean temporaryThrows;

        Fake() {
            super("test-cloud", "test-key", "test-secret");
        }

        @Override
        Map<?, ?> uploadImage(byte[] image, Map<String, Object> options) throws Exception {
            uploadOptions = options;
            if (uploadThrows) {
                throw new Exception("upload down");
            }
            return resource;
        }

        @Override
        Map<?, ?> findResource(String publicId, Map<String, Object> options) throws Exception {
            lookupOptions = options;
            if (lookupThrows) {
                throw new Exception("lookup down");
            }
            if (lookupNotList) {
                return Map.of("resources", "not-a-list");
            }
            Object resources = lookupEmpty ? List.of()
                    : lookupNonMap ? List.of("not-a-map") : List.of(resource);
            return Map.of("resources", resources);
        }

        @Override
        Map<?, ?> destroyImage(String publicId, Map<String, Object> options) throws Exception {
            deleteOptions = options;
            if (deleteThrows) {
                throw new Exception("delete down");
            }
            return Map.of("result", deleteResult);
        }

        @Override
        String privateDownload(String publicId, String format, Map<String, Object> options) throws Exception {
            if (temporaryThrows) {
                throw new Exception("download down");
            }
            return super.privateDownload(publicId, format, options);
        }
    }

    @Test
    void refusesUnconfiguredStorageAndPublicDelivery() {
        var missing = new CloudinaryMediaStorage("", "", "");
        var asset = new MediaStorage.Asset("asset", "announcements/test", "image",
                "authenticated", "png", 10, 2, 2);
        assertThatThrownBy(() -> missing.temporaryAccess(asset, Instant.now().plusSeconds(300)))
                .isInstanceOf(ApiException.class);
        var configured = new CloudinaryMediaStorage("test-cloud", "test-key", "test-secret");
        assertThatThrownBy(() -> configured.temporaryAccess(new MediaStorage.Asset("asset",
                "announcements/test", "image", "upload", "png", 10, 2, 2),
                Instant.now().plusSeconds(300))).isInstanceOf(ApiException.class);
    }

    @Test
    void generatesExpiringAuthenticatedDownloadWithoutNetwork() {
        var storage = new CloudinaryMediaStorage("test-cloud", "test-key", "test-secret");
        var asset = new MediaStorage.Asset("asset", "announcements/test", "image",
                "authenticated", "png", 10, 2, 2);
        String url = storage.temporaryAccess(asset, Instant.now().plusSeconds(300));
        assertThat(url).contains("test-cloud").contains("announcements%2Ftest")
                .contains("expires_at=").contains("api_key=test-key");
        assertThat(url).doesNotContain("test-secret");
    }

    @Test
    void uploadLookupAndDeleteUsePrivateSettingsAndRejectUnsafeResource() {
        var storage = new Fake();
        var asset = storage.upload(new byte[]{1, 2}, ID);
        assertThat(asset.assetId()).isEqualTo("asset-1");
        assertThat(storage.uploadOptions).containsEntry("type", "authenticated")
                .containsEntry("overwrite", false).containsEntry("transformation", "fl_force_strip")
                .containsEntry("public_id", ID).containsEntry("resource_type", "image");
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
        assertThatThrownBy(() -> storage.upload(new byte[]{1}, ID)).isInstanceOf(ApiException.class);
        storage.deleteResult = "failed";
        assertThatThrownBy(() -> storage.delete(ID)).isInstanceOf(ApiException.class);
    }

    @Test
    void handlesUnexpectedLookupShapesAndDeleteResult() {
        var storage = new Fake();
        storage.lookupNotList = true;
        assertThat(storage.find(ID)).isEmpty();

        storage.lookupNotList = false;
        storage.lookupNonMap = true;
        assertThatThrownBy(() -> storage.find(ID))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_GATEWAY);

        storage.lookupNonMap = false;
        storage.deleteResult = "not found";
        assertThatCode(() -> storage.delete(ID)).doesNotThrowAnyException();
    }

    @Test
    void wrapsProviderFailuresAsBadGateway() {
        var storage = new Fake();
        storage.uploadThrows = true;
        assertThatThrownBy(() -> storage.upload(new byte[]{1}, ID))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_GATEWAY);

        storage.uploadThrows = false;
        storage.lookupThrows = true;
        assertThatThrownBy(() -> storage.find(ID))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_GATEWAY);

        storage.lookupThrows = false;
        storage.deleteThrows = true;
        assertThatThrownBy(() -> storage.delete(ID))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_GATEWAY);

        var asset = new MediaStorage.Asset("asset", ID, "image", "authenticated", "png", 10, 2, 2);
        storage.temporaryThrows = true;
        assertThatThrownBy(() -> storage.temporaryAccess(asset, Instant.now().plusSeconds(300)))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_GATEWAY);
    }

    @Test
    void rejectsMalformedOrUnsafeUploadResources() {
        var storage = new Fake();
        assertThatThrownBy(() -> {
            storage.resource = resourceWith("public_id", "other");
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> {
            storage.resource = resourceWith("resource_type", "video");
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> {
            storage.resource = resourceWith("type", "upload");
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> {
            storage.resource = resourceWith("format", "gif");
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> {
            storage.resource = resourceWith("asset_id", " ");
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> {
            storage.resource = resourceWith("asset_id", 123);
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsInvalidUploadDimensionsAndSize() {
        var storage = new Fake();

        assertThatThrownBy(() -> {
            storage.resource = resourceWith("bytes", 0);
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> {
            storage.resource = resourceWith("width", 0);
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> {
            storage.resource = resourceWith("height", 0);
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        Map<String, Object> huge = new HashMap<>(RESOURCE);
        huge.put("width", 10_000);
        huge.put("height", 10_000);
        assertThatThrownBy(() -> {
            storage.resource = huge;
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);

        assertThatThrownBy(() -> {
            storage.resource = resourceWithout("bytes");
            storage.upload(new byte[]{1}, ID);
        }).isInstanceOf(ApiException.class);
    }
}
