package co.edu.unicauca.community_service.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import co.edu.unicauca.community_service.exception.ApiException;

class AnnouncementAttachmentValidatorTest {

    private final AnnouncementAttachmentValidator validator = new AnnouncementAttachmentValidator();

    @Test
    void allowsPdfJpgPngByMagicBytes() throws Exception {
        var pdf = new MockMultipartFile("attachment", "doc.pdf", "application/octet-stream", new byte[]{0x25, 0x50, 0x44, 0x46, 0x2D});
        assertThat(validator.validate(pdf).contentType()).isEqualTo("application/pdf");
        var png = new MockMultipartFile("attachment", "img.png", "text/plain", new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D});
        assertThat(validator.validate(png).contentType()).isEqualTo("image/png");
        var jpg = new MockMultipartFile("attachment", "img.jpg", "image/png", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0});
        assertThat(validator.validate(jpg).contentType()).isEqualTo("image/jpeg");
    }

    @Test
    void rejectsFakeExtensionByMagicBytes() {
        MockMultipartFile fake = new MockMultipartFile("attachment", "malicious.pdf", "application/pdf", new byte[]{0x00, 0x01, 0x02});
        assertThatThrownBy(() -> validator.validate(fake))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);
    }

    @Test
    void rejectsTooLarge() {
        byte[] big = new byte[5 * 1024 * 1024 + 1];
        big[0] = 0x25;
        big[1] = 0x50;
        big[2] = 0x44;
        big[3] = 0x46;
        MockMultipartFile file = new MockMultipartFile("attachment", "doc.pdf", "application/pdf", big);
        assertThatThrownBy(() -> validator.validate(file))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @Test
    void cleansFileName() {
        var pdf = new MockMultipartFile("attachment", "../../evil.pdf", "application/pdf", new byte[]{0x25, 0x50, 0x44, 0x46});
        var validated = validator.validate(pdf);
        assertThat(validated.fileName()).isEqualTo("evil.pdf");
    }

    @Test
    void returnsNullForMissingOrEmptyAttachment() {
        assertThat(validator.validate(null)).isNull();
        assertThat(validator.validate(new MockMultipartFile("attachment", new byte[0]))).isNull();
    }

    @Test
    void rejectsShortOrUnknownMagicBytes() {
        var shortPdf = new MockMultipartFile("attachment", "doc.pdf", "application/pdf", new byte[]{0x25, 0x50});
        assertThatThrownBy(() -> validator.validate(shortPdf))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);
        var unknown = new MockMultipartFile("attachment", "doc.pdf", "application/pdf", new byte[]{0x00, 0x01});
        assertThatThrownBy(() -> validator.validate(unknown))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);
    }

    @Test
    void rejectsEmptyStreamAndSpoofedSize() throws Exception {
        MultipartFile emptyStream = mock(MultipartFile.class);
        when(emptyStream.isEmpty()).thenReturn(false);
        when(emptyStream.getSize()).thenReturn(1L);
        when(emptyStream.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
        assertThatThrownBy(() -> validator.validate(emptyStream))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);

        MultipartFile spoofed = mock(MultipartFile.class);
        when(spoofed.isEmpty()).thenReturn(false);
        when(spoofed.getSize()).thenReturn(1L);
        when(spoofed.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[AnnouncementAttachmentValidator.MAX_BYTES + 1]));
        assertThatThrownBy(() -> validator.validate(spoofed))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @Test
    void wrapsUnreadableInputStreamAsBadRequest() throws Exception {
        MultipartFile broken = mock(MultipartFile.class);
        when(broken.isEmpty()).thenReturn(false);
        when(broken.getSize()).thenReturn(10L);
        when(broken.getInputStream()).thenThrow(new IOException("broken"));
        assertThatThrownBy(() -> validator.validate(broken))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);
    }

    @Test
    void sanitizesFileNamesAndDefaultsToArchivo() {
        assertThat(validator.validate(pdfWithName(null)).fileName()).isEqualTo("archivo");
        assertThat(validator.validate(pdfWithName("   ")).fileName()).isEqualTo("archivo");
        assertThat(validator.validate(pdfWithName("a\u0001b<c>:d\"e|f?g*h;i&j.pdf")).fileName())
                .isEqualTo("abcdefghij.pdf");
        assertThat(validator.validate(pdfWithName("<><>")).fileName()).isEqualTo("archivo");
        assertThat(validator.validate(pdfWithName("x".repeat(150) + ".pdf")).fileName()).hasSize(100);
        assertThat(validator.validate(pdfWithName("C:\\tmp\\factura.pdf")).fileName())
                .isEqualTo("factura.pdf");
    }

    @Test
    void validatedDefensivelyCopiesBytesAndHandlesNull() {
        byte[] original = {1, 2, 3};
        var validated = new AnnouncementAttachmentValidator.Validated(original, "application/pdf", "a.pdf");
        original[0] = 9;
        byte[] exposed = validated.bytes();
        exposed[1] = 9;
        assertThat(validated.bytes()).containsExactly(1, 2, 3);

        var nullable = new AnnouncementAttachmentValidator.Validated(null, "application/pdf", "a.pdf");
        assertThat(nullable.bytes()).isNull();
    }

    private static MultipartFile pdfWithName(String name) {
        return new MockMultipartFile("attachment", name, "application/pdf",
                new byte[]{0x25, 0x50, 0x44, 0x46});
    }
}
