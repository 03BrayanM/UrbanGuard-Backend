package co.edu.unicauca.identity_service.client;

import co.edu.unicauca.identity_service.exception.ProfilePhotoException;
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
    private static final List<String> FORMATS = List.of("jpg", "jpeg", "png", "webp");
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
            return parse(uploadImage(image, ObjectUtils.asMap("resource_type", "image", "type", "authenticated",
                    "public_id", publicId, "overwrite", false, "transformation", "fl_force_strip")), publicId);
        } catch (ProfilePhotoException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    @Override
    public Optional<Asset> find(String publicId) {
        requireConfigured();
        try {
            Object resources = findResource(publicId,
                    ObjectUtils.asMap("resource_type", "image", "type", "authenticated")).get("resources");
            if (!(resources instanceof List<?> list) || list.isEmpty()) return Optional.empty();
            if (!(list.getFirst() instanceof Map<?, ?> resource)) throw unavailable();
            return Optional.of(parse(resource, publicId));
        } catch (ProfilePhotoException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    @Override
    public void delete(String publicId) {
        requireConfigured();
        try {
            Object result = destroyImage(publicId,
                    ObjectUtils.asMap("resource_type", "image", "type", "authenticated", "invalidate", true))
                    .get("result");
            if (!"ok".equals(result) && !"not found".equals(result)) throw unavailable();
        } catch (ProfilePhotoException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    @Override
    public String temporaryAccess(String publicId, String format, Instant expiresAt) {
        requireConfigured();
        if (!FORMATS.contains(format)) throw unavailable();
        try {
            String url = privateDownload(publicId, format, ObjectUtils.asMap("resource_type", "image",
                    "type", "authenticated", "expires_at", expiresAt.getEpochSecond(), "attachment", false));
            if (url == null || !url.startsWith("https://")) throw unavailable();
            return url;
        } catch (ProfilePhotoException ex) {
            throw ex;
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

    private Asset parse(Map<?, ?> result, String expectedPublicId) {
        if (result == null || !expectedPublicId.equals(result.get("public_id"))
                || !"image".equals(result.get("resource_type"))
                || !"authenticated".equals(result.get("type"))
                || !(result.get("format") instanceof String format) || !FORMATS.contains(format)
                || !(result.get("asset_id") instanceof String assetId) || assetId.isBlank()
                || !(result.get("bytes") instanceof Number bytes) || bytes.longValue() <= 0
                || !(result.get("width") instanceof Number width) || width.intValue() <= 0
                || !(result.get("height") instanceof Number height) || height.intValue() <= 0
                || (long) width.intValue() * height.intValue() > 64_000_000L) throw unavailable();
        return new Asset(assetId, expectedPublicId, "jpeg".equals(format) ? "jpg" : format);
    }

    private void requireConfigured() {
        if (!configured) throw new ProfilePhotoException(HttpStatus.SERVICE_UNAVAILABLE,
                "Almacenamiento de imágenes no configurado");
    }

    private static ProfilePhotoException unavailable() {
        return new ProfilePhotoException(HttpStatus.BAD_GATEWAY, "Almacenamiento de imágenes no disponible");
    }
}
