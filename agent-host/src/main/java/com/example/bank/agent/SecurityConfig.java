package com.example.bank.agent;

import java.util.List;
import java.util.Objects;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {

    /** Stands in for the bank's own app, where the customer approves a transfer. */
    @Bean
    @Order(1)
    SecurityFilterChain customerConfirmations(HttpSecurity http) {
        return http
                .securityMatcher("/confirmations/**")
                .csrf(csrf -> csrf.disable()) // Basic auth on each call, no cookies
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests.anyRequest().hasRole("CUSTOMER"))
                .httpBasic(Customizer.withDefaults())
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain agentApi(HttpSecurity http, AgentHostProperties bank) {
        return http
                .csrf(csrf -> csrf.disable()) // Bearer tokens only, no cookies
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/.well-known/poppy.json", "/openapi.json").permitAll()
                        .requestMatchers("/agent/**").hasAuthority("SCOPE_transactions:read")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server
                        .jwt(Customizer.withDefaults())
                        // RFC 9728. Poppy 1.0 section 3.2: resource is exactly the bank's domain.
                        .protectedResourceMetadata(metadata -> metadata.protectedResourceMetadataCustomizer(
                                resource -> resource
                                        .resource(bank.publicUrl())
                                        .authorizationServer(bank.issuer())
                                        .scope("transactions:read")
                                        .scope("payments:send")
                                        // Spring says true by default. This demo has no mTLS.
                                        .tlsClientCertificateBoundAccessTokens(false))))
                .build();
    }

    /** Accepts Poppy access tokens that were issued for the bank's front door, and nothing else. */
    @Bean
    JwtDecoder poppyTokenDecoder(AgentHostProperties bank) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(bank.issuer() + "/oauth2/jwks").build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(bank.issuer()),
                new JwtClaimValidator<>("exp", Objects::nonNull),
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(bank.publicUrl())),
                new JwtClaimValidator<>("client_id", Objects::nonNull)));
        return decoder;
    }

    @Bean
    UserDetailsService customers() {
        // The same demo customer the auth server knows.
        return new InMemoryUserDetailsManager(
                User.withUsername("maya").password("{noop}password").roles("CUSTOMER").build());
    }
}
