package com.logiflow.delivery.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KeycloakRoleConverterTests {

    private final KeycloakRoleConverter converter = new KeycloakRoleConverter();

    @ParameterizedTest
    @ValueSource(strings = {"CLIENT", "DRIVER", "ADMIN"})
    void shouldConvertEachBusinessRole(String role) {
        assertEquals(List.of("ROLE_" + role),
                authorities(Map.of("realm_access", Map.of("roles", List.of(role)))));
    }

    @Test
    void shouldConvertMultipleRolesInEncounterOrder() {
        assertEquals(List.of("ROLE_DRIVER", "ROLE_CLIENT", "ROLE_ADMIN"),
                authorities(Map.of("realm_access",
                        Map.of("roles", List.of("DRIVER", "CLIENT", "ADMIN")))));
    }

    @Test
    void shouldDeduplicateBusinessRoles() {
        assertEquals(List.of("ROLE_CLIENT", "ROLE_ADMIN"),
                authorities(Map.of("realm_access",
                        Map.of("roles", List.of("CLIENT", "ADMIN", "CLIENT", "ADMIN")))));
    }

    @Test
    void shouldIgnoreUnknownRolesWithoutNormalizingThem() {
        assertEquals(List.of("ROLE_CLIENT"),
                authorities(Map.of("realm_access",
                        Map.of("roles", List.of("SUPER_ADMIN", "client", "ROLE_ADMIN",
                                " ADMIN ", "", "CLIENT")))));
    }

    @Test
    void shouldIgnoreTechnicalKeycloakRoles() {
        assertEquals(List.of(),
                authorities(Map.of("realm_access", Map.of("roles",
                        List.of("offline_access", "uma_authorization", "default-roles-smartdelivery")))));
    }

    @Test
    void shouldReturnNoAuthoritiesWhenRolesAndScopesAreAbsent() {
        assertEquals(List.of(), authorities(Map.of()));
    }

    @Test
    void shouldPreserveScopesWhenRealmAccessIsAbsent() {
        assertEquals(List.of("SCOPE_openid", "SCOPE_delivery:read"),
                authorities(Map.of("scope", "openid delivery:read")));
    }

    @Test
    void shouldPreserveScopesWhenRolesAreAbsent() {
        assertEquals(List.of("SCOPE_openid"),
                authorities(Map.of("scope", "openid", "realm_access", Map.of())));
    }

    @Test
    void shouldPreserveScopesWhenRolesAreEmpty() {
        assertEquals(List.of("SCOPE_openid"),
                authorities(Map.of("scope", "openid",
                        "realm_access", Map.of("roles", List.of()))));
    }

    @ParameterizedTest
    @MethodSource("invalidRealmAccess")
    void shouldIgnoreInvalidRealmAccessAndKeepScopes(Object realmAccess) {
        Jwt jwt = jwt(Map.of("scope", "openid"), realmAccess);
        assertEquals(List.of("SCOPE_openid"), authorityNames(jwt));
    }

    static Stream<Arguments> invalidRealmAccess() {
        return Stream.of(
                Arguments.of((Object) null),
                Arguments.of("ADMIN"),
                Arguments.of(List.of("ADMIN")),
                Arguments.of(42),
                Arguments.of(true)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidRoles")
    void shouldIgnoreInvalidRolesAndKeepScopes(Object roles) {
        Jwt jwt = jwt(Map.of("scope", "openid"), Collections.singletonMap("roles", roles));
        assertEquals(List.of("SCOPE_openid"), authorityNames(jwt));
    }

    static Stream<Arguments> invalidRoles() {
        return Stream.of(
                Arguments.of((Object) null),
                Arguments.of("ADMIN"),
                Arguments.of(Map.of("ADMIN", true)),
                Arguments.of(42),
                Arguments.of(true),
                Arguments.of((Object) new String[]{"ADMIN"})
        );
    }

    @Test
    void shouldIgnoreNonTextualRoleValuesButKeepValidSiblings() {
        List<Object> roles = Arrays.asList(
                42, true, null, Map.of("name", "ADMIN"), List.of("DRIVER"),
                new StringBuilder("ADMIN"), "DRIVER", "CLIENT");
        assertEquals(List.of("ROLE_DRIVER", "ROLE_CLIENT"),
                authorities(Map.of("realm_access", Map.of("roles", roles))));
    }

    @Test
    void shouldPreserveStringScopesAlongsideRoles() {
        assertEquals(List.of("SCOPE_openid", "SCOPE_delivery:read", "ROLE_CLIENT"),
                authorities(Map.of("scope", "openid delivery:read",
                        "realm_access", Map.of("roles", List.of("CLIENT")))));
    }

    @Test
    void shouldPreserveScpCollectionAlongsideRoles() {
        assertEquals(List.of("SCOPE_openid", "SCOPE_delivery:write", "ROLE_DRIVER"),
                authorities(Map.of("scp", List.of("openid", "delivery:write"),
                        "realm_access", Map.of("roles", List.of("DRIVER")))));
    }

    @Test
    void shouldDeduplicateScopesAndKeepRoleAndScopeNamespacesSeparate() {
        assertEquals(List.of("SCOPE_ADMIN", "SCOPE_openid", "ROLE_ADMIN"),
                authorities(Map.of("scope", "ADMIN openid ADMIN",
                        "realm_access", Map.of("roles", List.of("ADMIN", "ADMIN")))));
    }

    @Test
    void shouldIgnoreClientRolesOutsideRealmAccess() {
        assertEquals(List.of("SCOPE_openid"),
                authorities(Map.of("scope", "openid",
                        "resource_access", Map.of("logiflow-api",
                                Map.of("roles", List.of("ADMIN"))))));
    }

    private List<String> authorities(Map<String, Object> claims) {
        return authorityNames(Jwt.withTokenValue("unit-test-token")
                .header("alg", "RS256")
                .subject("unit-test-user")
                .claims(values -> values.putAll(claims))
                .build());
    }

    private Jwt jwt(Map<String, Object> claims, Object realmAccess) {
        return Jwt.withTokenValue("unit-test-token")
                .header("alg", "RS256")
                .subject("unit-test-user")
                .claims(values -> {
                    values.putAll(claims);
                    values.put("realm_access", realmAccess);
                })
                .build();
    }

    private List<String> authorityNames(Jwt jwt) {
        return converter.convert(jwt).stream().map(GrantedAuthority::getAuthority).toList();
    }
}
