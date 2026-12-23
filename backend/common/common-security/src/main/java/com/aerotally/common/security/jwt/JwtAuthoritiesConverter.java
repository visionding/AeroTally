package com.aerotally.common.security.jwt;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Maps {@code permissions} claims directly to authorities and {@code roles} to {@code ROLE_*} authorities.
 */
public class JwtAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {

    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        for (String role : AuthClaims.stringList(jwt.getClaim(JwtClaims.ROLES))) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
        }
        for (String permission : AuthClaims.stringList(jwt.getClaim(JwtClaims.PERMISSIONS))) {
            authorities.add(new SimpleGrantedAuthority(permission));
        }
        return authorities;
    }
}
