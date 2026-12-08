package com.logiflow.api.controller;

import com.logiflow.api.dto.MeResponse;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api")
public class IdentityController {

    private static final Set<String> BUSINESS_AUTHORITIES =
            Set.of("ROLE_CLIENT", "ROLE_DRIVER", "ROLE_ADMIN");

    @GetMapping("/me")
    public MeResponse me(JwtAuthenticationToken authentication) {

        List<String> roles = authentication.getAuthorities()
                .stream()
                .map(GrantedAuthority::getAuthority)
                .filter(BUSINESS_AUTHORITIES::contains)
                .map(authority -> authority.substring(5))
                .distinct()
                .sorted()
                .toList();

        return new MeResponse(
                authentication.getToken().getSubject(),
                authentication.getToken()
                        .getClaimAsString("preferred_username"),
                roles
        );
    }

    @GetMapping("/client/test")
    public Map<String, String> clientTest() {
        return Map.of("message", "Client test endpoint");
    }

    @GetMapping("/driver/test")
    public Map<String, String> driverTest() {
        return Map.of("message", "Driver test endpoint");
    }

    @GetMapping("/admin/test")
    public Map<String, String> adminTest() {
        return Map.of("message", "Admin test endpoint");
    }
}