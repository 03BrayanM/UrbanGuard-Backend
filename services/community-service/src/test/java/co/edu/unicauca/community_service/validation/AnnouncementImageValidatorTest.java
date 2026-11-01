package co.edu.unicauca.community_service.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

import co.edu.unicauca.community_service.exception.ApiException;

class AnnouncementImageValidatorTest {
    private final AnnouncementImageValidator validator = new AnnouncementImageValidator();

    private MockMultipartFile file(String format, String mime) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), format, out);
        return new MockMultipartFile("attachment", "evidence." + format, mime, out.toByteArray());
    }

    @Test
    void acceptsDecodedPngAndJpegAndHashesOriginalBytes() throws Exception {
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
        assertThat(validator.validate(new MockMultipartFile("attachment", "evidence.webp",
                "image/webp", webp)).format()).isEqualTo("webp");
    }

    @Test
    void rejectsMissingEmptyOversizeMismatchAndCorruptImages() throws Exception {
        assertThatThrownBy(() -> validator.validate(null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("attachment", new byte[0])))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("attachment", "huge.png",
                "image/png", new byte[AnnouncementImageValidator.MAX_BYTES + 1])))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validate(file("png", "image/jpeg")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validate(new MockMultipartFile("attachment", "fake.png",
                "image/png", new byte[]{1, 2, 3}))).isInstanceOf(ApiException.class);
    }

    @Test
    void validatedUsesArrayContentAndDoesNotExposeMutableOrLoggedBytes() {
        byte[] original = {11, 22, 33};
        var first = new AnnouncementImageValidator.Validated(original, "digest", "png", 2, 3);
        var same = new AnnouncementImageValidator.Validated(new byte[]{11, 22, 33}, "digest", "png", 2, 3);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(first.toString()).contains("bytesLength=3", "format=png").doesNotContain("[11, 22, 33]");
        original[0] = 99;
        byte[] obtained = first.bytes();
        obtained[1] = 99;
        assertThat(first.bytes()).containsExactly(11, 22, 33);
    }

    @Test
    void validatedEqualityRejectsNullDifferentTypeAndDifferentFields() {
        var base = new AnnouncementImageValidator.Validated(new byte[]{1}, "digest", "png", 2, 3);
        assertThat(base.equals(base)).isTrue();
        assertThat(base.equals(null)).isFalse();
        assertThat(base.equals("other")).isFalse();
        assertThat(base).isNotEqualTo(new AnnouncementImageValidator.Validated(new byte[]{1}, "digest", "png", 9, 3));
        assertThat(base).isNotEqualTo(new AnnouncementImageValidator.Validated(new byte[]{1}, "digest", "png", 2, 9));
        assertThat(base).isNotEqualTo(new AnnouncementImageValidator.Validated(new byte[]{2}, "digest", "png", 2, 3));
        assertThat(base).isNotEqualTo(new AnnouncementImageValidator.Validated(new byte[]{1}, "other", "png", 2, 3));
        assertThat(base).isNotEqualTo(new AnnouncementImageValidator.Validated(new byte[]{1}, "digest", "jpg", 2, 3));
    }

    @Test
    void acceptsJpgAliasAndCaseInsensitiveDeclaredType() throws Exception {
        assertThat(validator.validate(file("jpg", "image/jpg")).format()).isEqualTo("jpg");
        var png = file("png", "image/png");
        var upper = new MockMultipartFile("attachment", "evidence.png", "IMAGE/PNG", png.getBytes());
        assertThat(validator.validate(upper).format()).isEqualTo("png");
    }

    @Test
    void rejectsNullDeclaredTypeAndUnsupportedFormat() throws Exception {
        var png = file("png", "image/png");
        var noType = new MockMultipartFile("attachment", "evidence.png", null, png.getBytes());
        assertThatThrownBy(() -> validator.validate(noType))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.UNSUPPORTED_MEDIA_TYPE);

        var gif = file("gif", "image/gif");
        assertThatThrownBy(() -> validator.validate(gif))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }
}
