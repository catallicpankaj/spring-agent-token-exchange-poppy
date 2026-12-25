package com.example.bank.auth;

import java.time.Duration;
import java.util.UUID;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

@Configuration
class Clients {

    static final String AGENT_HOST = "agent-host";
    static final String LEGACY_AGENT_HOST = "legacy-agent-host";

    static final String READ_SCOPE = "transactions:read";
    static final String SEND_SCOPE = "payments:send";

    @Bean
    RegisteredClientRepository registeredClients(BankAuthProperties bank) {
        // The customer's personal agent. Poppy 1.0 section 4.1: the client_id is an HTTPS URL
        // and the client authenticates with private_key_jwt.
        RegisteredClient personalAgent = client(bank.personalAgent().clientId())
                .clientName("Maya's assistant")
                .clientAuthenticationMethod(ClientAuthenticationMethod.PRIVATE_KEY_JWT)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUri(bank.personalAgent().redirectUri())
                .scope(READ_SCOPE)
                .scope(SEND_SCOPE)
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(true)
                        .requireAuthorizationConsent(true)
                        .jwkSetUrl(bank.personalAgent().jwksUri())
                        .tokenEndpointAuthenticationSigningAlgorithm(SignatureAlgorithm.ES256)
                        .build())
                .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(10)).build())
                .build();

        // The bank's agent host. It gets an actor token with client_credentials, then swaps the
        // customer's Poppy token for a narrow internal token.
        RegisteredClient agentHost = client(AGENT_HOST)
                .clientSecret(bank.agentHostSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .authorizationGrantType(AuthorizationGrantType.TOKEN_EXCHANGE)
                .scope(READ_SCOPE)
                .scope(SEND_SCOPE)
                .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(bank.internalTokenTtl()).build())
                .build();

        // Only for the shared service credential trap. One broad credential for every customer.
        RegisteredClient legacyAgentHost = client(LEGACY_AGENT_HOST)
                .clientSecret(bank.legacyAgentHostSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scope(READ_SCOPE)
                .scope(SEND_SCOPE)
                .build();

        return new InMemoryRegisteredClientRepository(personalAgent, agentHost, legacyAgentHost);
    }

    private static RegisteredClient.Builder client(String clientId) {
        return RegisteredClient.withId(UUID.randomUUID().toString()).clientId(clientId);
    }
}
