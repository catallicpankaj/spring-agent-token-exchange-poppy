package com.example.bank.agent;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import com.example.bank.mandate.Grant;
import com.example.bank.mandate.InternalTokenDecoders;
import com.example.bank.mandate.Mandate;
import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** Swaps the customer's Poppy token for one internal token per service (RFC 8693). */
@Component
@Profile("!trap-shared-credential & !trap-over-scoped-token")
class TokenExchangeAccess implements DownstreamAccess {

    private static final String ACCESS_TOKEN = "urn:ietf:params:oauth:token-type:access_token";

    private final RestClient authServer;
    private final JwtDecoder transactionsTokens;
    private final JwtDecoder paymentsTokens;
    private volatile ActorToken actorToken = new ActorToken("", Instant.MIN);

    TokenExchangeAccess(RestClient.Builder builder, AgentHostProperties bank) {
        this.authServer = builder.baseUrl(bank.issuer())
                .defaultHeaders(headers -> headers.setBasicAuth(bank.client().id(), bank.client().secret()))
                .build();
        this.transactionsTokens = InternalTokenDecoders.forService(
                bank.issuer(), "transactions-service", Set.of(bank.client().id()));
        this.paymentsTokens = InternalTokenDecoders.forService(
                bank.issuer(), "payments-service", Set.of(bank.client().id()));
    }

    @Override
    public Tokens tokensFor(Jwt poppyToken) {
        String transactions = exchange(poppyToken.getTokenValue(), "transactions-service");
        String payments = exchange(poppyToken.getTokenValue(), "payments-service");

        Mandate forTransactions = Mandate.from(transactionsTokens.decode(transactions));
        Mandate forPayments = Mandate.from(paymentsTokens.decode(payments));
        List<Grant> grants = Stream.concat(forTransactions.grants().stream(), forPayments.grants().stream()).toList();
        return new Tokens(transactions, payments, new Mandate(forPayments.customer(), forPayments.actor(),
                forPayments.personalAgent(), grants));
    }

    private String exchange(String subjectToken, String audience) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "urn:ietf:params:oauth:grant-type:token-exchange");
        form.add("subject_token", subjectToken);
        form.add("subject_token_type", ACCESS_TOKEN);
        // The auth server fills act.sub from this token, so our name in the act claim is proven
        // and not just something we typed into the request.
        form.add("actor_token", actorToken());
        form.add("actor_token_type", ACCESS_TOKEN);
        form.add("audience", audience);
        return requestToken(form).accessToken();
    }

    private String actorToken() {
        ActorToken current = actorToken;
        if (current.expiresAt().isBefore(Instant.now().plusSeconds(30))) {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            TokenResponse response = requestToken(form);
            current = new ActorToken(response.accessToken(), Instant.now().plusSeconds(response.expiresIn()));
            actorToken = current;
        }
        return current.value();
    }

    private TokenResponse requestToken(MultiValueMap<String, String> form) {
        return authServer.post().uri("/oauth2/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(TokenResponse.class);
    }

    private record ActorToken(String value, Instant expiresAt) {
    }

    record TokenResponse(@JsonProperty("access_token") String accessToken, @JsonProperty("expires_in") long expiresIn) {
    }
}
