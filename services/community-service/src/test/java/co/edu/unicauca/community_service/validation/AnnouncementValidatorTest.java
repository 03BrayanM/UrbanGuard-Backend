package co.edu.unicauca.community_service.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata;
import co.edu.unicauca.community_service.exception.ApiException;

class AnnouncementValidatorTest {

    private final AnnouncementValidator validator = new AnnouncementValidator();

    @Test
    void rejectsBlank() {
        assertThatThrownBy(() -> validator.validate(new CreateAnnouncementMetadata(" ", "body")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validate(new CreateAnnouncementMetadata("title", " ")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsControlChars() {
        assertThatThrownBy(() -> validator.validate(new CreateAnnouncementMetadata("title\n", "body")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.validate(new CreateAnnouncementMetadata("title", "bo\rdy")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Datos inválidos");
    }

    @Test
    void rejectsNullMetadata() {
        assertThatThrownBy(() -> validator.validate(null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Datos inválidos");
    }

    @Test
    void treatsNullTitleAndBodyAsBlank() {
        assertThatThrownBy(() -> validator.validate(new CreateAnnouncementMetadata(null, "body")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("título");
        assertThatThrownBy(() -> validator.validate(new CreateAnnouncementMetadata("title", null)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("cuerpo");
    }

    @Test
    void rejectsTooLongTitleAndBody() {
        assertThatThrownBy(() -> validator.validate(new CreateAnnouncementMetadata("x".repeat(101), "body")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("título supera");
        assertThatThrownBy(() -> validator.validate(new CreateAnnouncementMetadata("title", "x".repeat(2001))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("cuerpo supera");
    }

    @Test
    void normalizesWhitespaceOnValidMetadata() {
        CreateAnnouncementMetadata valid = validator.validate(
                new CreateAnnouncementMetadata("  Aviso  ", "  Cuerpo  "));

        assertThat(valid.title()).isEqualTo("Aviso");
        assertThat(valid.body()).isEqualTo("Cuerpo");
    }
}
