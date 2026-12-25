package com.example.bank.mandate;

import java.math.BigDecimal;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * What the token check in payments-service costs on the CPU. It leaves out HTTP, the token exchange
 * and the model. {@code decodeOnly} is what a plain resource server already pays, so the
 * difference between it and {@code decodeAndCheckMandate} is what the mandate adds.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class MandateCheckBenchmark {

    private static final String ISSUER = "http://localhost:9000";

    private final BigDecimal amount = new BigDecimal("480.00");
    private NimbusJwtDecoder plain;
    private NimbusJwtDecoder withMandate;
    private String token;

    @Setup
    public void createToken() throws Exception {
        RSAKey key = new RSAKeyGenerator(2048).generate();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), new JWTClaimsSet.Builder()
                .issuer(ISSUER).subject("maya").audience("payments-service")
                .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
                .claim("act", Map.of("iss", ISSUER, "sub", "agent-host",
                        "act", Map.of("sub", "https://agent.example/agent.json")))
                .claim("authorization_details", List.of(Map.of("type", "payment", "actions", List.of("read"))))
                .build());
        jwt.sign(new RSASSASigner(key));
        token = jwt.serialize();

        RSAPublicKey publicKey = key.toRSAPublicKey();
        plain = NimbusJwtDecoder.withPublicKey(publicKey).build();
        plain.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        withMandate = NimbusJwtDecoder.withPublicKey(publicKey).build();
        withMandate.setJwtValidator(
                InternalTokenDecoders.validator(ISSUER, "payments-service", Set.of("agent-host")));
    }

    @Benchmark
    public Object decodeOnly() {
        return plain.decode(token);
    }

    @Benchmark
    public boolean decodeAndCheckMandate() {
        return Mandate.from(withMandate.decode(token)).allowsTransfer(amount, "USD");
    }
}
