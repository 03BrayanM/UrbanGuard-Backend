package co.edu.unicauca.community_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.edu.unicauca.community_service.dto.request.VerificationRequest;
import co.edu.unicauca.community_service.service.activation.ActivationCodeVerifier;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class ActivationControllerTest {

    @Test
    void verifyNoRegistraElCodigoDeActivacionEnLosLogs() {
        ActivationCodeVerifier verifier = mock(ActivationCodeVerifier.class);
        StrictRequestParser parser = mock(StrictRequestParser.class);
        when(parser.parse(anyString(), eq(VerificationRequest.class)))
                .thenReturn(new VerificationRequest("SECRET1"));
        ActivationController controller = new ActivationController(verifier, parser);

        Logger logger = (Logger) LoggerFactory.getLogger(ActivationController.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            controller.verify("{\"code\":\"SECRET1\"}");
        } finally {
            logger.detachAppender(appender);
        }

        verify(verifier).verify("SECRET1");
        assertThat(appender.list)
                .isNotEmpty()
                .allSatisfy(event -> assertThat(event.getFormattedMessage()).doesNotContain("SECRET1"));
    }
}
