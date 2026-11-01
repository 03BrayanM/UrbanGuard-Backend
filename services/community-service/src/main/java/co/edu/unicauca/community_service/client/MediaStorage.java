package co.edu.unicauca.community_service.client;

import java.time.Instant;
import java.util.Optional;

public interface MediaStorage {

    record Asset(String assetId, String publicId, String resourceType, String deliveryType,
            String format, long bytes, int width, int height) {
    }

    Asset upload(byte[] image, String publicId);

    Optional<Asset> find(String publicId);

    void delete(String publicId);

    String temporaryAccess(Asset asset, Instant expiresAt);
}
