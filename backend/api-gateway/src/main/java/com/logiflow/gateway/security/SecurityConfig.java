package com.logiflow.gateway.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.authentication.ServerAuthenticationEntryPointFailureHandler;
import org.springframework.web.cors.reactive.CorsUtils;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    public ReactiveJwtAuthenticationConverterAdapter jwtAuthenticationConverter() {

        JwtAuthenticationConverter converter =
                new JwtAuthenticationConverter();

        converter.setJwtGrantedAuthoritiesConverter(
                new KeycloakRoleConverter()
        );

        return new ReactiveJwtAuthenticationConverterAdapter(
                converter
        );
    }

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            ReactiveJwtAuthenticationConverterAdapter jwtAuthenticationConverter,
            SecurityErrorHandler securityErrorHandler
    ) {

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)

                .securityContextRepository(
                        NoOpServerSecurityContextRepository.getInstance()
                )

                .requestCache(cache -> cache.requestCache(
                        NoOpServerRequestCache.getInstance()
                ))

                .authorizeExchange(auth -> auth

                        .matchers(exchange ->
                                CorsUtils.isPreFlightRequest(exchange.getRequest())
                                        ? ServerWebExchangeMatcher.MatchResult.match()
                                        : ServerWebExchangeMatcher.MatchResult.notMatch()
                        ).permitAll()

                        .pathMatchers(
                                "/actuator/health",
                                "/actuator/health/liveness",
                                "/actuator/health/readiness"
                        ).permitAll()

                        .pathMatchers("/api/me")
                        .authenticated()

                        .pathMatchers("/api/client/test")
                        .hasRole("CLIENT")

                        .pathMatchers("/api/driver/test")
                        .hasRole("DRIVER")

                        .pathMatchers("/api/admin/test")
                        .hasRole("ADMIN")

                        .pathMatchers("/api/deliveries/*/pickup/**", "/api/deliveries/*/drop-off/**",
                                "/api/deliveries/*/return/**", "/api/deliveries/*/driver-history")
                        .hasRole("DRIVER")

                        .pathMatchers("/api/deliveries/**")
                        .hasAnyRole("CLIENT", "ADMIN")

                        .pathMatchers("/api/drivers/me/**")
                        .hasRole("DRIVER")

                        .pathMatchers("/api/drivers/**")
                        .hasRole("ADMIN")

                        .pathMatchers("/api/tracking/me/**")
                        .hasRole("DRIVER")

                        .pathMatchers("/api/tracking/deliveries/**")
                        .hasAnyRole("CLIENT", "ADMIN")

                        .pathMatchers("/api/tracking/**")
                        .hasRole("ADMIN")

                        .anyExchange().authenticated()
                )

                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(securityErrorHandler)
                        .accessDeniedHandler(securityErrorHandler)
                )

                .oauth2ResourceServer(oauth2 -> oauth2

                        .authenticationEntryPoint(securityErrorHandler)

                        .authenticationFailureHandler(
                                new ServerAuthenticationEntryPointFailureHandler(
                                        securityErrorHandler
                                )
                        )

                        .accessDeniedHandler(securityErrorHandler)

                        .jwt(jwt -> jwt
                                .jwtAuthenticationConverter(
                                        jwtAuthenticationConverter
                                )
                        )
                )

                .build();
    }
}