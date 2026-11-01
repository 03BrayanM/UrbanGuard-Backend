package co.edu.unicauca.community_service.validation;

import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata;
import co.edu.unicauca.community_service.exception.ApiException;

@Component
public class AnnouncementValidator {

    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
    private static final int MAX_TITLE = 100;
    private static final int MAX_BODY = 2000;

    public CreateAnnouncementMetadata validate(CreateAnnouncementMetadata metadata) {
        if (metadata == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Datos inválidos");
        }
        if (hasControlChars(metadata.title()) || hasControlChars(metadata.body())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Datos inválidos");
        }
        String title = normalize(metadata.title());
        String body = normalize(metadata.body());
        if (title.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El título es obligatorio");
        }
        if (body.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El cuerpo es obligatorio");
        }
        if (title.length() > MAX_TITLE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El título supera 100 caracteres");
        }
        if (body.length() > MAX_BODY) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El cuerpo supera 2000 caracteres");
        }
        return new CreateAnnouncementMetadata(title, body);
    }

    private boolean hasControlChars(String value) {
        return value != null && CONTROL.matcher(value).find();
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }
}
