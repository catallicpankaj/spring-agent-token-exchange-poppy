package com.example.bank.agent;

import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** The two old setups. They exist so the tests can show the attack working. */
@Configuration
class TrapAccess {

    /** Trap 1: the agent host uses its own broad credential for every customer. */
    @Bean
    @Profile("trap-shared-credential")
    DownstreamAccess sharedCredential(RestClient.Builder builder, AgentHostProperties bank) {
        RestClient authServer = builder.baseUrl(bank.issuer())
                .defaultHeaders(headers -> headers.setBasicAuth(bank.client().id(), bank.client().secret()))
                .build();
        return poppyToken -> {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("scope", "transactions:read payments:send");
            Map<?, ?> response = authServer.post().uri("/oauth2/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(Map.class);
            String shared = (String) response.get("access_token");
            return new DownstreamAccess.Tokens(shared, shared, null);
        };
    }

    /** Trap 2: the agent host passes the customer's own token straight through. */
    @Bean
    @Profile("trap-over-scoped-token")
    DownstreamAccess forwardedToken() {
        return poppyToken -> new DownstreamAccess.Tokens(
                poppyToken.getTokenValue(), poppyToken.getTokenValue(), null);
    }
}
