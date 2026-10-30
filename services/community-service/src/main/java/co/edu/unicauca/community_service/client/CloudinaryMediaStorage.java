package co.edu.unicauca.community_service.client;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;

import co.edu.unicauca.community_service.exception.ApiException;

@Component
public class CloudinaryMediaStorage implements MediaStorage {

    private static final Logger log = LoggerFactory.getLogger(CloudinaryMediaStorage.class);
    private static final List<String> ALLOWED_FORMATS = List.of("jpg", "jpeg", "png", "webp");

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
        } catch (ApiException ex) {
            log.error("Cloudinary upload response failed image validation");
            throw ex;
        } catch (Exception ex) {
            log.error("Cloudinary image upload request failed ({})", ex.getClass().getSimpleName());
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
            if (!(resources instanceof List<?> list) || list.isEmpty()) {
                return Optional.empty();
            }
            if (!(list.getFirst() instanceof Map<?, ?> resource)) {
                throw unavailable();
            }
            return Optional.of(asset(resource, publicId));
        } catch (ApiException ex) {
            log.error("Cloudinary lookup response failed image validation");
            throw ex;
        } catch (Exception ex) {
            log.error("Cloudinary image lookup request failed ({})", ex.getClass().getSimpleName());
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
            if (!"ok".equals(status) && !"not found".equals(status)) {
                throw unavailable();
            }
        } catch (ApiException ex) {
            log.error("Cloudinary delete response was not successful");
            throw ex;
        } catch (Exception ex) {
            log.error("Cloudinary image deletion request failed ({})", ex.getClass().getSimpleName());
            throw unavailable();
        }
    }

    @Override
    public String temporaryAccess(Asset asset, Instant expiresAt) {
        requireConfigured();
        if (!"image".equals(asset.resourceType()) || !"authenticated".equals(asset.deliveryType())) {
            throw unavailable();
        }
        try {
            return privateDownload(asset.publicId(), asset.format(),
                    ObjectUtils.asMap("resource_type", "image", "type", "authenticated",
                            "expires_at", expiresAt.getEpochSecond(), "attachment", false));
        } catch (Exception ex) {
            log.error("Cloudinary private image access failed ({})", ex.getClass().getSimpleName());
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
                || !"authenticated".equals(type) || !ALLOWED_FORMATS.contains(format)) {
            throw unavailable();
        }
        try {
            long bytes = ((Number) result.get("bytes")).longValue();
            int width = ((Number) result.get("width")).intValue();
            int height = ((Number) result.get("height")).intValue();
            if (bytes <= 0 || width <= 0 || height <= 0 || (long) width * height > 64_000_000L) {
                throw unavailable();
            }
            return new Asset(value(result, "asset_id"), publicId, resourceType, type, format,
                    bytes, width, height);
        } catch (ClassCastException | NullPointerException ex) {
            throw unavailable();
        }
    }

    private String value(Map<?, ?> result, String key) {
        Object value = result.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw unavailable();
        }
        return text;
    }

    private void requireConfigured() {
        if (!configured) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Almacenamiento de imágenes no configurado");
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "Almacenamiento de imágenes no disponible");
    }
}
