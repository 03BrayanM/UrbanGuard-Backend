package co.edu.unicauca.community_service.service.activation;

import co.edu.unicauca.community_service.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Verificador exclusivamente provisional para el prototipo. */
@Component
public class FixedActivationCodeVerifier implements ActivationCodeVerifier {

    private final String fixedCode;

    public FixedActivationCodeVerifier(@Value("${app.activation.fixed-code}") String fixedCode) {
        this.fixedCode = fixedCode;
    }

    @Override
    public void verify(String code) {
        if (!fixedCode.equals(code)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Código de activación inválido");
        }
    }
}
