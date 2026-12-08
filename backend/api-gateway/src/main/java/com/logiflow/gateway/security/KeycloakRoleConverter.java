package com.logiflow.gateway.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * @author marwane
 **/
public class KeycloakRoleConverter
        implements Converter<Jwt, Collection<GrantedAuthority>> {

    private static final Set<String> BUSINESS_ROLES =
            Set.of("CLIENT", "DRIVER", "ADMIN");

    private final JwtGrantedAuthoritiesConverter scopeConverter =
            new JwtGrantedAuthoritiesConverter();

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {

        Set<GrantedAuthority> authorities =
                new LinkedHashSet<>(scopeConverter.convert(jwt));

        Object realmAccess = jwt.getClaims().get("realm_access");

        if (realmAccess instanceof Map<?, ?> realm) {

            Object roles = realm.get("roles");

            if (roles instanceof Collection<?> roleList) {

                for (Object role : roleList) {
                    if (role instanceof String roleName
                            && BUSINESS_ROLES.contains(roleName)) {

                        authorities.add(
                                new SimpleGrantedAuthority("ROLE_" + roleName)
                        );
                    }
                }
            }
        }

        return authorities;
    }
}
