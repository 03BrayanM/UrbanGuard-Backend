package co.edu.unicauca.community_service.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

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
}
