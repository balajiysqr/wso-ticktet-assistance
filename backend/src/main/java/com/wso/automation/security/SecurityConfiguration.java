package com.wso.automation.security;

import com.wso.automation.config.Settings;
import java.util.*;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {
    private static final Set<String> ROLES = Set.of("VIEWER", "OPERATOR", "APPROVER", "ADMIN");

    @Bean
    @Order(1)
    SecurityFilterChain internal(HttpSecurity http, Settings settings) throws Exception {
        http.securityMatcher("/internal/**")
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        if (settings.local()) {
            return http.authorizeHttpRequests(auth -> auth.anyRequest().denyAll()).build();
        }
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri("https://www.googleapis.com/oauth2/v3/certs").build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer("https://accounts.google.com"),
            validator(jwt -> jwt.getAudience().contains(settings.pushAudience())
                && settings.pushEmail().equals(jwt.getClaimAsString("email"))
                && Boolean.TRUE.equals(jwt.getClaim("email_verified")))));
        return http.authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.POST, "/internal/pubsub/tickets",
                "/internal/pubsub/dead-letter").authenticated().anyRequest().denyAll())
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(decoder))).build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain applicationSecurity(HttpSecurity http, Settings settings) throws Exception {
        if (settings.local()) {
            http.httpBasic(Customizer.withDefaults()).userDetailsService(new InMemoryUserDetailsManager(
                User.withUsername("viewer").password("{noop}local-viewer").roles("VIEWER").build(),
                User.withUsername("operator").password("{noop}local-operator").roles("VIEWER", "OPERATOR").build(),
                User.withUsername("approver").password("{noop}local-approver").roles("VIEWER", "APPROVER").build(),
                User.withUsername("admin").password("{noop}local-admin").roles("VIEWER", "OPERATOR", "APPROVER", "ADMIN").build()));
        } else {
            NimbusJwtDecoder decoder = JwtDecoders.fromIssuerLocation(settings.issuer());
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(settings.issuer()),
                validator(jwt -> jwt.getAudience().contains(settings.audience()))));
            http.oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(token -> {
                Object claim = token.getClaims().get(settings.rolesClaim());
                List<SimpleGrantedAuthority> authorities = (claim instanceof Collection<?> list ? list : List.of())
                    .stream().filter(value -> value instanceof String && ROLES.contains(value))
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList();
                return new JwtAuthenticationToken(token, authorities);
            })));
        }
        return http.csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/servicenow").permitAll()
                .requestMatchers("/actuator/health", "/", "/index.html", "/*.js", "/*.css", "/*.ico",
                    "/dashboard", "/tickets", "/tickets/*", "/approvals", "/audit", "/auth/callback",
                    "/api/v1/auth/config").permitAll()
                .requestMatchers(HttpMethod.GET, "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").hasRole("ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/v1/configuration").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/tickets/*/retry").hasAnyRole("OPERATOR", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/approvals/propose/*").hasAnyRole("OPERATOR", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/approvals/*/**").hasRole("APPROVER")
                .requestMatchers(HttpMethod.GET, "/api/v1/**").hasAnyRole("VIEWER", "OPERATOR", "APPROVER", "ADMIN")
                .anyRequest().denyAll()).build();
    }

    private static OAuth2TokenValidator<Jwt> validator(java.util.function.Predicate<Jwt> test) {
        return jwt -> test.test(jwt) ? OAuth2TokenValidatorResult.success()
            : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid token audience or identity", null));
    }
}
