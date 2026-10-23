package co.edu.unicauca.security_service.validation;

import co.edu.unicauca.security_service.exception.PatrolApiException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PatrolImageValidatorTest {
    private final PatrolImageValidator validator = new PatrolImageValidator();

    private MockMultipartFile file(String format, String mime) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), format, out);
        return new MockMultipartFile("image", "evidence." + format, mime, out.toByteArray());
    }

    @Test void acceptsDecodedPngAndJpegAndHashesOriginalBytes() throws Exception {
        var png = file("png", "image/png");
        var result = validator.validate(png);
        assertThat(result.width()).isEqualTo(2);
        assertThat(result.height()).isEqualTo(3);
        assertThat(result.format()).isEqualTo("png");
        assertThat(result.sha256()).hasSize(64);
        assertThat(result.bytes()).isEqualTo(png.getBytes());
        assertThat(validator.validate(file("jpg", "image/jpeg")).format()).isEqualTo("jpg");
        byte[] webp = java.util.Base64.getDecoder().decode(
                "UklGRjwAAABXRUJQVlA4IDAAAADQAQCdASoCAAIAAUAmJaACdLoB+AADsAD+8ut//NgVzXPv9//S4P0uD9Lg/9KQAAA=");
        assertThat(validator.validate(new MockMultipartFile("image", "evidence.webp",
                "image/webp", webp)).format()).isEqualTo("webp");
    }

    @Test void rejectsMissingEmptyOversizeMismatchAndCorruptImages() throws Exception {
        assertThatThrownBy(() -> validator.validate(null)).isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("image", new byte[0])))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("image", "huge.png",
                "image/png", new byte[PatrolImageValidator.MAX_BYTES + 1])))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> validator.validate(file("png", "image/jpeg")))
                .isInstanceOf(PatrolApiException.class);
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("image", "fake.png",
                "image/png", new byte[]{1, 2, 3}))).isInstanceOf(PatrolApiException.class);
        byte[] truncated = file("png", "image/png").getBytes();
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("image", "broken.png",
                "image/png", java.util.Arrays.copyOf(truncated, truncated.length / 2))))
                .isInstanceOf(PatrolApiException.class);
    }

    @Test void validatesHighlyCompressedLargeImageWithBoundedDecodedSample() throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(3000, 3000, BufferedImage.TYPE_BYTE_GRAY), "png", out);
        var image = new MockMultipartFile("image", "large.png", "image/png", out.toByteArray());
        var validated = validator.validate(image);
        assertThat(validated.width()).isEqualTo(3000);
        assertThat(validated.height()).isEqualTo(3000);
    }

    @Test void validatedUsesArrayContentAndDoesNotExposeMutableOrLoggedBytes() {
        byte[] original = {11, 22, 33};
        var first = new PatrolImageValidator.Validated(original, "digest", "png", 2, 3);
        var same = new PatrolImageValidator.Validated(new byte[]{11, 22, 33}, "digest", "png", 2, 3);
        var third = new PatrolImageValidator.Validated(new byte[]{11, 22, 33}, "digest", "png", 2, 3);
        var different = new PatrolImageValidator.Validated(new byte[]{11, 22, 34}, "digest", "png", 2, 3);
        var differentDimensions = new PatrolImageValidator.Validated(new byte[]{11, 22, 33},
                "digest", "png", 3, 2);
        var differentMetadata = new PatrolImageValidator.Validated(new byte[]{11, 22, 33},
                "digest", "jpg", 2, 3);

        assertThat(first.equals(first)).isTrue();
        assertThat(first).isEqualTo(same).isEqualTo(third).hasSameHashCodeAs(same);
        assertThat(same).isEqualTo(first).isEqualTo(third);
        assertThat(first).isEqualTo(same);
        assertThat(first).isNotEqualTo(different).isNotEqualTo(differentDimensions)
                .isNotEqualTo(differentMetadata).isNotEqualTo(null);
        assertThat(first.toString()).contains("bytesLength=3", "format=png")
                .doesNotContain("[11, 22, 33]");

        original[0] = 99;
        byte[] obtained = first.bytes();
        obtained[1] = 99;
        assertThat(first.bytes()).containsExactly(11, 22, 33);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
    }
}
