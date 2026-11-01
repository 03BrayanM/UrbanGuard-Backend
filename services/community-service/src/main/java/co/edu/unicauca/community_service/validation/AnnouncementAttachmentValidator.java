package co.edu.unicauca.community_service.validation;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import co.edu.unicauca.community_service.exception.ApiException;

@Component
public class AnnouncementAttachmentValidator {

    public static final int MAX_BYTES = 5 * 1024 * 1024;

    private static final byte[] PDF_MAGIC = new byte[]{0x25, 0x50, 0x44, 0x46};
    private static final byte[] PNG_MAGIC = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47};
    private static final byte[] JPG_MAGIC1 = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    public record Validated(byte[] bytes, String contentType, String fileName) {
        public Validated {
            bytes = bytes == null ? null : bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes == null ? null : bytes.clone();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Validated other)) {
                return false;
            }
            return Arrays.equals(bytes, other.bytes)
                    && Objects.equals(contentType, other.contentType)
                    && Objects.equals(fileName, other.fileName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(Arrays.hashCode(bytes), contentType, fileName);
        }

        @Override
        public String toString() {
            return "Validated[bytes=" + Arrays.toString(bytes)
                    + ", contentType=" + contentType
                    + ", fileName=" + fileName + "]";
        }
    }

    public Validated validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return null;
        }
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "El archivo supera 5 MB");
        }
        byte[] bytes = readBounded(file);
        if (bytes.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Archivo inválido");
        }
        if (bytes.length > MAX_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "El archivo supera 5 MB");
        }
        Detected detected = detect(bytes);
        String cleaned = cleanName(file.getOriginalFilename());
        return new Validated(bytes, detected.contentType(), cleaned);
    }

    private byte[] readBounded(MultipartFile file) {
        try (InputStream input = file.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) != -1) {
                if (output.size() + read > MAX_BYTES) {
                    throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "El archivo supera 5 MB");
                }
                output.write(chunk, 0, read);
            }
            return output.toByteArray();
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Archivo inválido");
        }
    }

    private Detected detect(byte[] bytes) {
        if (startsWith(bytes, PDF_MAGIC)) {
            return new Detected("application/pdf");
        }
        if (startsWith(bytes, PNG_MAGIC)) {
            return new Detected("image/png");
        }
        if (bytes.length >= 3 && bytes[0] == JPG_MAGIC1[0] && bytes[1] == JPG_MAGIC1[1] && bytes[2] == JPG_MAGIC1[2]) {
            return new Detected("image/jpeg");
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "Formato de archivo no permitido");
    }

    private boolean startsWith(byte[] bytes, byte[] magic) {
        if (bytes.length < magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (bytes[i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    private String cleanName(String original) {
        if (original == null || original.isBlank()) {
            return "archivo";
        }
        String name = original.replace("\\", "/");
        int idx = name.lastIndexOf('/');
        if (idx >= 0) {
            name = name.substring(idx + 1);
        }
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isISOControl(c)) {
                continue;
            }
            if (c == '<' || c == '>' || c == ':' || c == '"' || c == '|' || c == '?' || c == '*' || c == ';' || c == '&') {
                continue;
            }
            sb.append(c);
        }
        String cleaned = sb.toString().trim();
        if (cleaned.isBlank()) {
            return "archivo";
        }
        if (cleaned.length() > 100) {
            cleaned = cleaned.substring(0, 100);
        }
        return cleaned;
    }

    private record Detected(String contentType) {
    }
}
