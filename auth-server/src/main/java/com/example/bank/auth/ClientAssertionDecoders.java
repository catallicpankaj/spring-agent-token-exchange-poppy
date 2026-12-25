package com.example.bank.auth;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

/**
 * Checks client assertions the way Poppy 1.0 section 4.1 asks. Spring's default also accepts the
 * token endpoint URL as audience and one signing algorithm per client. Poppy accepts only the
 * issuer, and requires both ES256 and PS384.
 */
class ClientAssertionDecoders implements JwtDecoderFactory<RegisteredClient> {

    private final String issuer;
    private final Map<String, JwtDecoder> decoders = new ConcurrentHashMap<>();

    ClientAssertionDecoders(String issuer) {
        this.issuer = issuer;
    }

    @Override
    public JwtDecoder createDecoder(RegisteredClient client) {
        return decoders.computeIfAbsent(client.getId(), id -> {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(client.getClientSettings().getJwkSetUrl())
                    .jwsAlgorithms(algorithms -> algorithms.addAll(
                            List.of(SignatureAlgorithm.ES256, SignatureAlgorithm.PS384)))
                    .build();
            decoder.setJwtValidator(validator(client.getClientId()));
            return decoder;
        });
    }

    private OAuth2TokenValidator<Jwt> validator(String clientId) {
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtClaimValidator<>("iss", clientId::equals),
                new JwtClaimValidator<>("sub", clientId::equals),
                new JwtClaimValidator<>("aud", List.of(issuer)::equals),
                new JwtClaimValidator<>("jti", Objects::nonNull),
                ClientAssertionDecoders::shortLived);
    }

    private static OAuth2TokenValidatorResult shortLived(Jwt jwt) {
        boolean valid = jwt.getIssuedAt() != null && jwt.getExpiresAt() != null
                && Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()).compareTo(Duration.ofMinutes(5)) <= 0;
        return valid ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_client", "The assertion may last 5 minutes at most", null));
    }
}
