package co.edu.unicauca.identity_service.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

class RequestLoggingFilterTest {

    private final RequestLoggingFilter filter = new RequestLoggingFilter();
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final HttpServletResponse response = mock(HttpServletResponse.class);
    private final FilterChain chain = mock(FilterChain.class);

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldLogAnonymousWhenThereIsNoAuthentication() throws Exception {
        filter.doFilterInternal(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(response).getStatus();
    }

    @Test
    void shouldLogAnonymousWhenPrincipalIsNotAJwt() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("usuario", "clave", List.of()));

        filter.doFilterInternal(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(response).getStatus();
    }

    @Test
    void shouldLogRequestEvenWhenChainFails() {
        assertThatThrownBy(() -> filter.doFilterInternal(request, response, (req, res) -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        verify(response).getStatus();
    }

    @Test
    void shouldReadMethodAndUriForLogging() throws Exception {
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/users/me");
        Jwt jwt = mock(Jwt.class);
        when(jwt.getSubject()).thenReturn("auth0|abc123");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(jwt, "token", List.of()));

        filter.doFilterInternal(request, response, chain);

        verify(request).getMethod();
        verify(request).getRequestURI();
        verify(response).getStatus();
    }

    @Test
    void shouldSanitizeCrlfInUriAndSubjectWhenLogging() throws Exception {
        when(request.getMethod()).thenReturn("GET");
        when(request.getRequestURI()).thenReturn("/api/users\r\nINFO forjado");
        Jwt jwt = mock(Jwt.class);
        when(jwt.getSubject()).thenReturn("auth0|u1\nWARN forjado");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(jwt, "token", List.of()));

        Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            filter.doFilterInternal(request, response, chain);
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).hasSize(1);
        String message = appender.list.get(0).getFormattedMessage();
        assertThat(message).doesNotContain("\r", "\n");
        assertThat(message).contains("/api/users__INFO forjado");
        assertThat(message).contains("auth0|u1_WARN forjado");
    }
}
