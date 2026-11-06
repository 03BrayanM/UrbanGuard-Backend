package co.edu.unicauca.identity_service.client;

import java.time.Instant;
import java.util.Optional;

public interface MediaStorage {
    record Asset(String assetId, String publicId, String format) { }

    Asset upload(byte[] image, String publicId);

    Optional<Asset> find(String publicId);

    void delete(String publicId);

    String temporaryAccess(String publicId, String format, Instant expiresAt);
}
