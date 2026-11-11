package co.edu.unicauca.identity_service.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final HttpServletResponse response = mock(HttpServletResponse.class);
    private final FilterChain chain = mock(FilterChain.class);
    private final AtomicReference<String> seenInMdc = new AtomicReference<>();

    @BeforeEach
    void setUp() throws Exception {
        MDC.clear();
        doAnswer(invocation -> {
            seenInMdc.set(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC));
            return null;
        }).when(chain).doFilter(request, response);
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void shouldReuseIncomingCorrelationId() throws Exception {
        when(request.getHeader(CorrelationIdFilter.CORRELATION_ID_HEADER)).thenReturn("cid-123");

        filter.doFilterInternal(request, response, chain);

        assertThat(seenInMdc.get()).isEqualTo("cid-123");
        verify(response).setHeader(CorrelationIdFilter.CORRELATION_ID_HEADER, "cid-123");
        assertThat(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC)).isNull();
    }

    @Test
    void shouldGenerateCorrelationIdWhenHeaderIsMissing() throws Exception {
        when(request.getHeader(CorrelationIdFilter.CORRELATION_ID_HEADER)).thenReturn(null);

        filter.doFilterInternal(request, response, chain);

        assertThat(seenInMdc.get()).isNotBlank().isNotEqualTo("cid-123");
        verify(response).setHeader(CorrelationIdFilter.CORRELATION_ID_HEADER, seenInMdc.get());
    }

    @Test
    void shouldGenerateCorrelationIdWhenHeaderIsBlank() throws Exception {
        when(request.getHeader(CorrelationIdFilter.CORRELATION_ID_HEADER)).thenReturn("   ");

        filter.doFilterInternal(request, response, chain);

        assertThat(seenInMdc.get()).isNotBlank().doesNotContain(" ");
    }

    @Test
    void shouldReplaceCorrelationIdWhenFormatIsInvalid() throws Exception {
        when(request.getHeader(CorrelationIdFilter.CORRELATION_ID_HEADER))
                .thenReturn("cid con espacios\nINFO forjado");

        filter.doFilterInternal(request, response, chain);

        assertThat(seenInMdc.get())
                .isNotBlank()
                .doesNotContain(" ", "\n")
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        verify(response).setHeader(CorrelationIdFilter.CORRELATION_ID_HEADER, seenInMdc.get());
    }

    @Test
    void shouldClearMdcWhenChainFails() {
        when(request.getHeader(CorrelationIdFilter.CORRELATION_ID_HEADER)).thenReturn("cid-error");

        assertThatThrownBy(() -> filter.doFilterInternal(request, response, (req, res) -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC)).isNull();
    }
}
