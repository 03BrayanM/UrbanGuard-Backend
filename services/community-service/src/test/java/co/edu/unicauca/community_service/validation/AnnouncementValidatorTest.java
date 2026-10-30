package co.edu.unicauca.community_service.validation;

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
    }
}
