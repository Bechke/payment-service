package com.bechke.payment.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // Webhook endpoint — Razorpay calls this directly (no JWT); verified by HMAC signature
                .requestMatchers(HttpMethod.POST, "/api/v1/payments/webhook").permitAll()
                // Actuator health check (used by discovery service)
                .requestMatchers("/actuator/**").permitAll()
                // Swagger UI
                .requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()
                // All other endpoints require a valid JWT
                .anyRequest().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
            );

        return http.build();
    }

    /**
     * Maps Keycloak realm roles (the nested realm_access.roles claim) to Spring
     * Security GrantedAuthorities so @PreAuthorize("hasRole('ADMIN')") works.
     *
     * JwtGrantedAuthoritiesConverter.setAuthoritiesClaimName only supports a
     * single top-level claim key — "realm_access.roles" is looked up literally
     * (jwt.getClaim("realm_access.roles")), not as a nested path, so it always
     * returned null and no admin ever actually got ROLE_ADMIN from this. Every
     * @PreAuthorize("hasRole('ADMIN')") endpoint here (GET /transactions, the
     * refund endpoints) has been unconditionally denying every caller — read
     * realm_access as a map and pull roles out of it directly instead.
     */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter jwtConverter = new JwtAuthenticationConverter();
        jwtConverter.setJwtGrantedAuthoritiesConverter(this::realmRoleAuthorities);
        return jwtConverter;
    }

    private Collection<GrantedAuthority> realmRoleAuthorities(org.springframework.security.oauth2.jwt.Jwt jwt) {
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        Object rolesClaim = realmAccess != null ? realmAccess.get("roles") : null;
        if (!(rolesClaim instanceof List<?> roles)) {
            return List.of();
        }
        return roles.stream()
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
                .collect(Collectors.toList());
    }
}
