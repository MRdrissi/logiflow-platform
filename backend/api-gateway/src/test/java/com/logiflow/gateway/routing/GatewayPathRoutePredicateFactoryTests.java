package com.logiflow.gateway.routing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.webflux.autoconfigure.WebFluxProperties;
import org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GatewayPathRoutePredicateFactoryTests {

    private final GatewayPathRoutePredicateFactory factory =
            new GatewayPathRoutePredicateFactory(
                    new PathRoutePredicateFactory(new WebFluxProperties())
            );

    @Test
    void shouldBeRegisteredAsGatewayPath() {
        assertEquals("GatewayPath", factory.name());
    }

    @Test
    void shouldParseSinglePattern() {
        assertEquals(
                List.of("/api/deliveries/**"),
                GatewayPathRoutePredicateFactory.parsePatterns("/api/deliveries/**")
        );
    }

    @Test
    void shouldParseTrimmedCommaSeparatedPatterns() {
        assertEquals(
                List.of("/api/me", "/api/discovery/**", "/api/admin/**"),
                GatewayPathRoutePredicateFactory.parsePatterns(
                        " /api/me , /api/discovery/**,,/api/admin/** "
                )
        );
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", ",", " , "})
    void shouldRejectMissingPatterns(String gatewayPath) {
        assertThrows(
                IllegalArgumentException.class,
                () -> GatewayPathRoutePredicateFactory.parsePatterns(gatewayPath)
        );
    }

    @Test
    void shouldMatchEveryAdvertisedPattern() {

        Predicate<ServerWebExchange> predicate = predicate(
                "/api/me,/api/discovery/**,/api/admin/**"
        );

        assertTrue(predicate.test(exchange("/api/me")));
        assertTrue(predicate.test(exchange("/api/discovery/test")));
        assertTrue(predicate.test(exchange("/api/admin/test")));
    }

    @Test
    void shouldNotMatchOtherServicePaths() {

        Predicate<ServerWebExchange> predicate = predicate(
                "/api/me,/api/discovery/**,/api/admin/**"
        );

        assertFalse(predicate.test(exchange("/api/deliveries/discovery/test")));
        assertFalse(predicate.test(exchange("/api/mexico")));
        assertFalse(predicate.test(exchange("/actuator/health")));
    }

    private Predicate<ServerWebExchange> predicate(String gatewayPath) {
        return factory.apply(
                new GatewayPathRoutePredicateFactory.Config()
                        .setPatterns(gatewayPath)
        );
    }

    private static ServerWebExchange exchange(String path) {
        return MockServerWebExchange.from(
                MockServerHttpRequest.get(path).build()
        );
    }
}
