package com.logiflow.gateway.routing;

import org.springframework.cloud.gateway.handler.predicate.AbstractRoutePredicateFactory;
import org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * Path predicate for discovered services whose {@code gateway-path}
 * metadata advertises one or more comma-separated path patterns.
 *
 * <p>Matching is delegated to the standard {@link PathRoutePredicateFactory}.
 * Registered under the name {@code GatewayPath}.
 */
@Component
public class GatewayPathRoutePredicateFactory
        extends AbstractRoutePredicateFactory<GatewayPathRoutePredicateFactory.Config> {

    private final PathRoutePredicateFactory pathRoutePredicateFactory;

    public GatewayPathRoutePredicateFactory(
            PathRoutePredicateFactory pathRoutePredicateFactory
    ) {
        super(Config.class);
        this.pathRoutePredicateFactory = pathRoutePredicateFactory;
    }

    @Override
    public List<String> shortcutFieldOrder() {
        return List.of("patterns");
    }

    @Override
    public Predicate<ServerWebExchange> apply(Config config) {

        return pathRoutePredicateFactory.apply(
                new PathRoutePredicateFactory.Config()
                        .setPatterns(parsePatterns(config.getPatterns()))
        );
    }

    static List<String> parsePatterns(String gatewayPath) {

        List<String> patterns = gatewayPath == null
                ? List.of()
                : Arrays.stream(gatewayPath.split(","))
                        .map(String::trim)
                        .filter(pattern -> !pattern.isEmpty())
                        .toList();

        if (patterns.isEmpty()) {
            throw new IllegalArgumentException(
                    "gateway-path must contain at least one path pattern"
            );
        }

        return patterns;
    }

    public static class Config {

        private String patterns;

        public String getPatterns() {
            return patterns;
        }

        public Config setPatterns(String patterns) {
            this.patterns = patterns;
            return this;
        }
    }
}
