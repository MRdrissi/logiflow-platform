package com.logiflow.gateway.security;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.server.BearerTokenServerAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.server.BearerTokenServerAccessDeniedHandler;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

@Component
public class SecurityErrorHandler
        implements ServerAuthenticationEntryPoint, ServerAccessDeniedHandler {

    private final BearerTokenServerAuthenticationEntryPoint authenticationEntryPoint =
            new BearerTokenServerAuthenticationEntryPoint();

    private final BearerTokenServerAccessDeniedHandler accessDeniedHandler =
            new BearerTokenServerAccessDeniedHandler();

    @Override
    public Mono<Void> commence(
            ServerWebExchange exchange,
            AuthenticationException exception
    ) {

        return authenticationEntryPoint
                .commence(deferCompletion(exchange), exception)
                .then(Mono.defer(() ->
                        writeSecurityError(exchange.getResponse())
                ));
    }

    @Override
    public Mono<Void> handle(
            ServerWebExchange exchange,
            AccessDeniedException exception
    ) {

        return accessDeniedHandler
                .handle(deferCompletion(exchange), exception)
                .then(Mono.defer(() ->
                        writeSecurityError(exchange.getResponse())
                ));
    }

    private ServerWebExchange deferCompletion(
            ServerWebExchange exchange
    ) {

        ServerHttpResponseDecorator response =
                new ServerHttpResponseDecorator(exchange.getResponse()) {

                    @Override
                    public Mono<Void> setComplete() {
                        return Mono.empty();
                    }
                };

        return exchange.mutate()
                .response(response)
                .build();
    }

    private Mono<Void> writeSecurityError(
            ServerHttpResponse response
    ) {

        if (response.isCommitted()) {
            return Mono.empty();
        }

        if (HttpStatus.UNAUTHORIZED.equals(response.getStatusCode())) {

            return writeJson(response, """
                    {
                        "status": 401,
                        "error": "UNAUTHORIZED",
                        "message": "Authentication required or invalid token"
                    }
                    """);
        }

        if (HttpStatus.FORBIDDEN.equals(response.getStatusCode())) {

            return writeJson(response, """
                    {
                        "status": 403,
                        "error": "FORBIDDEN",
                        "message": "Access denied"
                    }
                    """);
        }

        return response.setComplete();
    }

    private Mono<Void> writeJson(
            ServerHttpResponse response,
            String body
    ) {

        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);

        response.getHeaders()
                .setContentType(MediaType.APPLICATION_JSON);

        response.getHeaders()
                .setContentLength(bytes.length);

        return response.writeWith(
                Mono.fromSupplier(() ->
                        response.bufferFactory().wrap(bytes)
                )
        );
    }
}