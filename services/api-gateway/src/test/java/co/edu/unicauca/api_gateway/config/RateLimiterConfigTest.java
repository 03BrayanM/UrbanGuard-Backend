package co.edu.unicauca.api_gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

class RateLimiterConfigTest {

    private final RateLimiterConfig config = new RateLimiterConfig();

    @Test
    void clientIpResolverUsesHostStringWhenSocketAddressIsUnresolved() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/")
                .remoteAddress(InetSocketAddress.createUnresolved("gateway.local", 8080))
                .build());

        assertThat(config.clientIpKeyResolver().resolve(exchange).block()).isEqualTo("gateway.local");
    }

    @Test
    void clientIpResolverFallsBackToAnonymousForBlankHost() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/")
                .remoteAddress(InetSocketAddress.createUnresolved("  ", 8080))
                .build());

        assertThat(config.clientIpKeyResolver().resolve(exchange).block()).isEqualTo("anonymous");
    }

    @Test
    void clientIpResolverFallsBackToAnonymousWithoutRemoteAddress() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/").build());

        assertThat(config.clientIpKeyResolver().resolve(exchange).block()).isEqualTo("anonymous");
    }

    @Test
    void userResolverFallsBackToAnonymousWithoutPrincipalOrRemoteAddress() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/").build());

        assertThat(config.userKeyResolver().resolve(exchange).block()).isEqualTo("anonymous");
    }
}
