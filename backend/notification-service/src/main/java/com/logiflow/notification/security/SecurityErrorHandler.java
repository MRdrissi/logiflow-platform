package com.logiflow.notification.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
public class SecurityErrorHandler
        implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final BearerTokenAuthenticationEntryPoint authenticationEntryPoint =
            new BearerTokenAuthenticationEntryPoint();

    private final BearerTokenAccessDeniedHandler accessDeniedHandler =
            new BearerTokenAccessDeniedHandler();

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException {

        authenticationEntryPoint.commence(
                request,
                response,
                exception
        );

        if (response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
            writeJson(response, """
                    {
                        "status": 401,
                        "error": "UNAUTHORIZED",
                        "message": "Authentication required or invalid token"
                    }
                    """);
        }
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException exception
    ) throws IOException {

        accessDeniedHandler.handle(
                request,
                response,
                exception
        );

        writeJson(response, """
                {
                    "status": 403,
                    "error": "FORBIDDEN",
                    "message": "Access denied"
                }
                """);
    }

    private void writeJson(
            HttpServletResponse response,
            String body
    ) throws IOException {

        response.setContentType(MediaType.APPLICATION_JSON_VALUE);

        response.setCharacterEncoding(
                StandardCharsets.UTF_8.name()
        );

        response.getWriter().write(body);
    }
}
