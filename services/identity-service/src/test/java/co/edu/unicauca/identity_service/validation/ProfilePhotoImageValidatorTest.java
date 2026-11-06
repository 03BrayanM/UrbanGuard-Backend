package co.edu.unicauca.identity_service.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.edu.unicauca.identity_service.exception.ProfilePhotoException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

class ProfilePhotoImageValidatorTest {
    private final ProfilePhotoImageValidator validator = new ProfilePhotoImageValidator();

    @Test
    void acceptsDecodedJpegPngAndWebpWithoutTrustingFilename() throws Exception {
        assertThat(validator.validate(file("png", "image/png")).format()).isEqualTo("png");
        assertThat(validator.validate(file("jpg", "image/jpeg")).format()).isEqualTo("jpg");
        byte[] webp = Base64.getDecoder().decode(
                "UklGRjwAAABXRUJQVlA4IDAAAADQAQCdASoCAAIAAUAmJaACdLoB+AADsAD+8ut//NgVzXPv9//S4P0uD9Lg/9KQAAA=");
        assertThat(validator.validate(new MockMultipartFile("image", "other.txt", "image/webp", webp))
                .format()).isEqualTo("webp");
    }

    @Test
    void rejectsEmptyLargeFalseMimeAndCorruptImageWithExpectedStatuses() throws Exception {
        assertStatus(null, HttpStatus.BAD_REQUEST);
        assertStatus(new MockMultipartFile("image", new byte[0]), HttpStatus.BAD_REQUEST);
        assertStatus(new MockMultipartFile("image", "large.jpg", "image/jpeg",
                new byte[ProfilePhotoImageValidator.MAX_BYTES + 1]), HttpStatus.PAYLOAD_TOO_LARGE);
        assertStatus(file("png", "image/jpeg"), HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertStatus(file("gif", "image/gif"), HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertStatus(new MockMultipartFile("image", "fake.png", "image/png", new byte[] {1, 2, 3}),
                HttpStatus.BAD_REQUEST);
        byte[] png = file("png", "image/png").getBytes();
        assertStatus(new MockMultipartFile("image", "broken.png", "image/png",
                java.util.Arrays.copyOf(png, png.length / 2)), HttpStatus.BAD_REQUEST);
    }

    @Test
    void rejectsExcessiveDecodedDimensionsBeforeAllocatingPixels() throws Exception {
        byte[] png = file("png", "image/png").getBytes();
        ByteBuffer.wrap(png, 16, 8).putInt(9000).putInt(9000);
        CRC32 crc = new CRC32();
        crc.update(png, 12, 17);
        ByteBuffer.wrap(png, 29, 4).putInt((int) crc.getValue());
        assertStatus(new MockMultipartFile("image", "large-pixels.png", "image/png", png),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    void validatedBytesAreDefensiveCopies() throws Exception {
        byte[] original = file("png", "image/png").getBytes();
        var validated = new ProfilePhotoImageValidator.Validated(original, "png");
        byte first = validated.bytes()[0];
        original[0] = 0;
        byte[] exposed = validated.bytes();
        exposed[0] = 0;
        assertThat(validated.bytes()[0]).isEqualTo(first);
        assertThat(validated.format()).isEqualTo("png");
    }

    private MockMultipartFile file(String format, String mime) throws Exception {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), format, output);
        return new MockMultipartFile("image", "anything.bin", mime, output.toByteArray());
    }

    private void assertStatus(MockMultipartFile file, HttpStatus status) {
        assertThatThrownBy(() -> validator.validate(file))
                .isInstanceOfSatisfying(ProfilePhotoException.class,
                        exception -> assertThat(exception.getStatus()).isEqualTo(status));
    }
}
