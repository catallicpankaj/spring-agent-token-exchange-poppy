package com.example.bank.payments;

import java.util.Set;

import com.example.bank.mandate.InternalTokenDecoders;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) {
        return http
                .csrf(csrf -> csrf.disable()) // Bearer tokens only, no cookies
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .oauth2ResourceServer(server -> server.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    @Profile("!trap")
    JwtDecoder internalTokenDecoder(@Value("${bank.issuer}") String issuer, @Value("${bank.audience}") String audience,
            @Value("${bank.trusted-actors}") Set<String> trustedActors) {
        return InternalTokenDecoders.forService(issuer, audience, trustedActors);
    }

    /** The old setup: any token this issuer signed is good enough. No aud check, no act check. */
    @Bean
    @Profile("trap")
    JwtDecoder anyTokenDecoder(@Value("${bank.issuer}") String issuer) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(issuer + "/oauth2/jwks").build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }
}
