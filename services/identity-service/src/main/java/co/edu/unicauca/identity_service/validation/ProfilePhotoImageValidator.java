package co.edu.unicauca.identity_service.validation;

import co.edu.unicauca.identity_service.exception.ProfilePhotoException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class ProfilePhotoImageValidator {
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final long MAX_PIXELS = 64_000_000L;

    public static final class Validated {
        private final byte[] bytes;
        private final String format;

        public Validated(byte[] bytes, String format) {
            this.bytes = bytes.clone();
            this.format = format;
        }

        public byte[] bytes() { return bytes.clone(); }
        public String format() { return format; }
    }

    public Validated validate(MultipartFile file) {
        if (file == null || file.isEmpty()) throw error(HttpStatus.BAD_REQUEST, "Se requiere una imagen");
        if (file.getSize() > MAX_BYTES) throw error(HttpStatus.PAYLOAD_TOO_LARGE, "La imagen supera 5 MB");
        String declared = file.getContentType();
        if (declared == null || !(declared.equalsIgnoreCase("image/jpeg")
                || declared.equalsIgnoreCase("image/png") || declared.equalsIgnoreCase("image/webp")))
            throw unsupported();
        byte[] bytes = readBounded(file);
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (input == null) throw invalid();
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if ("jpeg".equals(format)) format = "jpg";
                if (!"jpg".equals(format) && !"png".equals(format) && !"webp".equals(format))
                    throw unsupported();
                if (!(declared.equalsIgnoreCase("image/" + format)
                        || "jpg".equals(format) && declared.equalsIgnoreCase("image/jpeg")))
                    throw unsupported();
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS)
                    throw invalid();
                ImageReadParam parameters = reader.getDefaultReadParam();
                int sample = (int) Math.ceil(Math.sqrt((double) width * height / 8_000_000));
                if (sample > 1) parameters.setSourceSubsampling(sample, sample, 0, 0);
                if (reader.read(0, parameters) == null) throw invalid();
                return new Validated(bytes, format);
            } finally {
                reader.dispose();
            }
        } catch (ProfilePhotoException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalid();
        }
    }

    private byte[] readBounded(MultipartFile file) {
        try (InputStream input = file.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int count;
            while ((count = input.read(chunk)) != -1) {
                if (output.size() + count > MAX_BYTES)
                    throw error(HttpStatus.PAYLOAD_TOO_LARGE, "La imagen supera 5 MB");
                output.write(chunk, 0, count);
            }
            if (output.size() == 0) throw error(HttpStatus.BAD_REQUEST, "Se requiere una imagen");
            return output.toByteArray();
        } catch (ProfilePhotoException ex) {
            throw ex;
        } catch (IOException ex) {
            throw invalid();
        }
    }

    private static ProfilePhotoException unsupported() {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Formato de imagen no permitido");
    }

    private static ProfilePhotoException invalid() {
        return error(HttpStatus.BAD_REQUEST, "Contenido de imagen inválido");
    }

    private static ProfilePhotoException error(HttpStatus status, String message) {
        return new ProfilePhotoException(status, message);
    }
}
