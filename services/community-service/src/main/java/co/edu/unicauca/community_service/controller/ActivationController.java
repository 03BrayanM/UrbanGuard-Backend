package co.edu.unicauca.community_service.controller;

import co.edu.unicauca.community_service.validation.StrictRequestParser;
import co.edu.unicauca.community_service.dto.request.VerificationRequest;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.service.activation.ActivationCodeVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/activations")
public class ActivationController {

    private static final Logger log = LoggerFactory.getLogger(ActivationController.class);

    private final ActivationCodeVerifier verifier;
    private final StrictRequestParser parser;

    public ActivationController(ActivationCodeVerifier verifier, StrictRequestParser parser) {
        this.verifier = verifier;
        this.parser = parser;
    }

    @PostMapping("/verification-requests")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestVerification(@RequestBody(required = false) String body) {
        if (body != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La petición no admite cuerpo");
        }
    }

    @PostMapping("/verifications")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verify(@RequestBody String body) {
        VerificationRequest request = parser.parse(body, VerificationRequest.class);
        // El código de activación es un secreto: nunca se registra su valor.
        log.info("Validando código de activación");
        verifier.verify(request.code());
    }
}
