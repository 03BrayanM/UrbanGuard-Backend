package co.edu.unicauca.community_service.validation;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import co.edu.unicauca.community_service.exception.ApiException;

@Component
public class AnnouncementImageValidator {

    public static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final long MAX_PIXELS = 64_000_000L;

    public record Validated(byte[] bytes, String sha256, String format, int width, int height) {
        public Validated {
            bytes = Objects.requireNonNull(bytes, "bytes").clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Validated that)) {
                return false;
            }
            return width == that.width && height == that.height
                    && Arrays.equals(bytes, that.bytes)
                    && Objects.equals(sha256, that.sha256)
                    && Objects.equals(format, that.format);
        }

        @Override
        public int hashCode() {
            int result = Arrays.hashCode(bytes);
            result = 31 * result + Objects.hashCode(sha256);
            result = 31 * result + Objects.hashCode(format);
            result = 31 * result + width;
            return 31 * result + height;
        }

        @Override
        public String toString() {
            return "Validated[bytesLength=" + bytes.length + ", sha256=" + sha256
                    + ", format=" + format + ", width=" + width + ", height=" + height + "]";
        }
    }

    public Validated validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "Se requiere una imagen");
        }
        if (file.getSize() > MAX_BYTES) {
            throw error(HttpStatus.PAYLOAD_TOO_LARGE, "La imagen supera 10 MB");
        }
        byte[] bytes = readBounded(file);
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (input == null) {
                throw invalid();
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw unsupported();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (format.equals("jpeg")) {
                    format = "jpg";
                }
                if (!format.equals("jpg") && !format.equals("png") && !format.equals("webp")) {
                    throw unsupported();
                }
                String declared = file.getContentType();
                if (declared == null || !declared.equalsIgnoreCase("image/" + format)
                        && !(format.equals("jpg") && declared.equalsIgnoreCase("image/jpeg"))) {
                    throw unsupported();
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
                    throw error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Dimensiones de imagen inválidas");
                }
                ImageReadParam parameters = reader.getDefaultReadParam();
                int sample = (int) Math.ceil(Math.sqrt((double) width * height / 8_000_000));
                if (sample > 1) {
                    parameters.setSourceSubsampling(sample, sample, 0, 0);
                }
                if (reader.read(0, parameters) == null) {
                    throw invalid();
                }
                return new Validated(bytes, hex(sha256(bytes)), format, width, height);
            } finally {
                reader.dispose();
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalid();
        }
    }

    private byte[] readBounded(MultipartFile file) {
        try (InputStream input = file.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) != -1) {
                if (output.size() + read > MAX_BYTES) {
                    throw error(HttpStatus.PAYLOAD_TOO_LARGE, "La imagen supera 10 MB");
                }
                output.write(chunk, 0, read);
            }
            if (output.size() == 0) {
                throw error(HttpStatus.BAD_REQUEST, "Se requiere una imagen");
            }
            return output.toByteArray();
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            throw invalid();
        }
    }

    public static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    private static ApiException invalid() {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Imagen dañada o ilegible");
    }

    private static ApiException unsupported() {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Formato de imagen no permitido");
    }

    private static ApiException error(HttpStatus status, String message) {
        return new ApiException(status, message);
    }
}
