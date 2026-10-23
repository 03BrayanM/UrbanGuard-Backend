package co.edu.unicauca.security_service.client;

import co.edu.unicauca.security_service.exception.PatrolApiException;
import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class CloudinaryMediaStorage implements MediaStorage {
    private final Cloudinary cloudinary;
    private final boolean configured;

    public CloudinaryMediaStorage(@Value("${app.cloudinary.cloud-name:}") String cloudName,
            @Value("${app.cloudinary.api-key:}") String apiKey,
            @Value("${app.cloudinary.api-secret:}") String apiSecret) {
        configured = !cloudName.isBlank() && !apiKey.isBlank() && !apiSecret.isBlank();
        cloudinary = new Cloudinary(ObjectUtils.asMap("cloud_name", cloudName, "api_key", apiKey,
                "api_secret", apiSecret, "secure", true));
    }


    @Override
    public Asset upload(byte[] image, String publicId) {
        requireConfigured();
        try {
            Map<?, ?> result = uploadImage(image, ObjectUtils.asMap(
                    "resource_type", "image", "type", "authenticated", "public_id", publicId,
                    "overwrite", false, "transformation", "fl_force_strip"));
            return asset(result, publicId);
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    @Override
    public Optional<Asset> find(String publicId) {
        requireConfigured();
        try {
            Map<?, ?> result = findResource(publicId,
                    ObjectUtils.asMap("resource_type", "image", "type", "authenticated"));
            Object resources = result.get("resources");
            if (!(resources instanceof List<?> list) || list.isEmpty()) return Optional.empty();
            if (!(list.getFirst() instanceof Map<?, ?> resource)) throw unavailable();
            return Optional.of(asset(resource, publicId));
        } catch (PatrolApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    @Override
    public void delete(String publicId) {
        requireConfigured();
        try {
            Map<?, ?> result = destroyImage(publicId,
                    ObjectUtils.asMap("resource_type", "image", "type", "authenticated", "invalidate", true));
            Object status = result.get("result");
            if (!"ok".equals(status) && !"not found".equals(status)) throw unavailable();
        } catch (PatrolApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    @Override
    public String temporaryAccess(Asset asset, Instant expiresAt) {
        requireConfigured();
        if (!"image".equals(asset.resourceType()) || !"authenticated".equals(asset.deliveryType()))
            throw unavailable();
        try {
            return privateDownload(asset.publicId(), asset.format(),
                    ObjectUtils.asMap("resource_type", "image", "type", "authenticated",
                            "expires_at", expiresAt.getEpochSecond(), "attachment", false));
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    Map<?, ?> uploadImage(byte[] image, Map<String, Object> options) throws Exception {
        return cloudinary.uploader().upload(image, options);
    }

    Map<?, ?> findResource(String publicId, Map<String, Object> options) throws Exception {
        return cloudinary.api().resourcesByIds(List.of(publicId), options);
    }

    Map<?, ?> destroyImage(String publicId, Map<String, Object> options) throws Exception {
        return cloudinary.uploader().destroy(publicId, options);
    }

    String privateDownload(String publicId, String format, Map<String, Object> options) throws Exception {
        return cloudinary.privateDownload(publicId, format, options);
    }

    private Asset asset(Map<?, ?> result, String expectedPublicId) {
        String publicId = value(result, "public_id");
        String resourceType = value(result, "resource_type");
        String type = value(result, "type");
        String format = value(result, "format");
        if (!expectedPublicId.equals(publicId) || !"image".equals(resourceType)
                || !"authenticated".equals(type) || !List.of("jpg", "jpeg", "png", "webp").contains(format))
            throw unavailable();
        try {
            long bytes = ((Number) result.get("bytes")).longValue();
            int width = ((Number) result.get("width")).intValue();
            int height = ((Number) result.get("height")).intValue();
            if (bytes <= 0 || width <= 0 || height <= 0 || (long) width * height > 64_000_000L)
                throw unavailable();
            return new Asset(value(result, "asset_id"), publicId, resourceType, type,
                    format, bytes, width, height);
        } catch (ClassCastException | NullPointerException ex) {
            throw unavailable();
        }
    }

    private String value(Map<?, ?> result, String key) {
        Object value = result.get(key);
        if (!(value instanceof String text) || text.isBlank()) throw unavailable();
        return text;
    }

    private void requireConfigured() {
        if (!configured) throw new PatrolApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "MEDIA_UNAVAILABLE", "Almacenamiento de imágenes no configurado");
    }

    private static PatrolApiException unavailable() {
        return new PatrolApiException(HttpStatus.BAD_GATEWAY, "MEDIA_UNAVAILABLE",
                "Almacenamiento de imágenes no disponible");
    }
}
