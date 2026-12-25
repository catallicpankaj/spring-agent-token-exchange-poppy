package com.example.bank.auth;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AccessTokenAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.context.AuthorizationServerContext;
import org.springframework.security.oauth2.server.authorization.context.AuthorizationServerContextHolder;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
class TokenExchangeTest {

    private static final String ACCESS_TOKEN = "urn:ietf:params:oauth:token-type:access_token";
    private static final String FRONT_DOOR = "http://localhost:8080";

    @Autowired
    MockMvc mvc;
    @Autowired
    RegisteredClientRepository clients;
    @Autowired
    OAuth2AuthorizationService authorizations;
    @Autowired
    AuthorizationServerSettings settings;

    @Test
    void readOnlyTokenBecomesAReadOnlyMandate() throws Exception {
        JsonNode response = json(exchange(poppyToken(FRONT_DOOR, 600, "transactions:read"), "payments-service", null));
        JWTClaimsSet claims = claims(response);

        assertThat(claims.getSubject()).isEqualTo("maya");
        assertThat(claims.getAudience()).containsExactly("payments-service");
        assertThat(claims.getClaim("act")).isEqualTo(Map.of(
                "iss", "http://localhost:9000",
                "sub", "agent-host",
                "act", Map.of("sub", "https://agent.example/agent.json")));
        assertThat(claims.getClaim("authorization_details"))
                .isEqualTo(List.of(Map.of("type", "payment", "actions", List.of("read"))));
        assertThat(response.get("expires_in").asInt()).isBetween(1, 300);
    }

    @Test
    void sendScopeAddsTheSendActionAndALimit() throws Exception {
        JWTClaimsSet claims = claims(json(exchange(
                poppyToken(FRONT_DOOR, 600, "transactions:read", "payments:send"), "payments-service", null)));

        assertThat(claims.getClaim("authorization_details")).isEqualTo(List.of(Map.of(
                "type", "payment",
                "actions", List.of("read", "send"),
                "limit", Map.of("currency", "USD", "amount", "500.00"))));
    }

    @Test
    void agentHostCannotAskForAScopeTheCustomerDidNotApprove() throws Exception {
        assertError(exchange(poppyToken(FRONT_DOOR, 600, "transactions:read"), "payments-service", "payments:send"),
                "invalid_scope");
    }

    /**
     * Shows why {@link MandateTokenExchangeProvider} exists. If this test starts to fail after an
     * upgrade, Spring Security has begun to compare the scopes itself.
     */
    @Test
    void springsOwnProviderWouldWidenTheScope() {
        RegisteredClient agentHost = clients.findByClientId("agent-host");
        var client = new OAuth2ClientAuthenticationToken(agentHost, ClientAuthenticationMethod.CLIENT_SECRET_BASIC, null);
        var springsProvider = new OAuth2TokenExchangeAuthenticationProvider(authorizations,
                context -> new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "issued", Instant.now(),
                        Instant.now().plusSeconds(60), context.getAuthorizedScopes()));

        AuthorizationServerContextHolder.setContext(serverContext());
        try {
            var result = (OAuth2AccessTokenAuthenticationToken) springsProvider.authenticate(
                    new OAuth2TokenExchangeAuthenticationToken(ACCESS_TOKEN,
                            poppyToken(FRONT_DOOR, 600, "transactions:read"), ACCESS_TOKEN, client, null, null,
                            Set.of(), Set.of("payments-service"), Set.of("payments:send"), Map.of()));
            assertThat(result.getAccessToken().getScopes()).containsExactly("payments:send");
        }
        finally {
            AuthorizationServerContextHolder.resetContext();
        }
    }

    @Test
    void internalTokenDoesNotOutliveThePoppyToken() throws Exception {
        JsonNode response = json(exchange(poppyToken(FRONT_DOOR, 60, "transactions:read"), "payments-service", null));
        assertThat(response.get("expires_in").asInt()).isLessThanOrEqualTo(60);
    }

    @Test
    void anExchangedTokenCannotBeExchangedAgain() throws Exception {
        String internal = json(exchange(poppyToken(FRONT_DOOR, 600, "transactions:read"), "transactions-service", null))
                .get("access_token").asString();
        assertError(exchange(internal, "payments-service", null), "invalid_grant");
    }

    @Test
    void unknownAudienceIsRefused() throws Exception {
        assertError(exchange(poppyToken(FRONT_DOOR, 600, "transactions:read"), "loans-service", null), "invalid_target");
    }

    @Test
    void theActorTokenIsRequired() throws Exception {
        MvcResult result = mvc.perform(exchangeRequest(
                poppyToken(FRONT_DOOR, 600, "transactions:read"), "payments-service")).andReturn();
        assertError(result, "invalid_request");
    }

    @Test
    void theActorTokenMustBelongToTheCaller() throws Exception {
        String someoneElse = json(mvc.perform(post("/oauth2/token")
                .with(httpBasic("legacy-agent-host", "legacy-agent-host-secret"))
                .param("grant_type", "client_credentials")).andReturn()).get("access_token").asString();
        MvcResult result = mvc.perform(exchangeRequest(
                poppyToken(FRONT_DOOR, 600, "transactions:read"), "payments-service")
                .param("actor_token", someoneElse).param("actor_token_type", ACCESS_TOKEN)).andReturn();
        assertError(result, "invalid_request");
    }

    private AuthorizationServerContext serverContext() {
        return new AuthorizationServerContext() {
            @Override
            public String getIssuer() {
                return settings.getIssuer();
            }

            @Override
            public AuthorizationServerSettings getAuthorizationServerSettings() {
                return settings;
            }
        };
    }

    private MvcResult exchange(String subjectToken, String audience, String scope) throws Exception {
        String actorToken = json(mvc.perform(post("/oauth2/token")
                .with(httpBasic("agent-host", "agent-host-secret"))
                .param("grant_type", "client_credentials")).andReturn()).get("access_token").asString();
        var request = exchangeRequest(subjectToken, audience)
                .param("actor_token", actorToken).param("actor_token_type", ACCESS_TOKEN);
        return mvc.perform(scope == null ? request : request.param("scope", scope)).andReturn();
    }

    private static MockHttpServletRequestBuilder exchangeRequest(String subjectToken, String audience) {
        return post("/oauth2/token")
                .with(httpBasic("agent-host", "agent-host-secret"))
                .param("grant_type", "urn:ietf:params:oauth:grant-type:token-exchange")
                .param("subject_token", subjectToken)
                .param("subject_token_type", ACCESS_TOKEN)
                .param("audience", audience);
    }

    /**
     * Stores a Poppy access token as if Maya had signed in. The real sign-in, with PKCE and the
     * consent page, runs in the demo module's tests.
     */
    private String poppyToken(String audience, long seconds, String... scopes) {
        RegisteredClient personalAgent = clients.findByClientId("https://agent.example/agent.json");
        Instant now = Instant.now();
        var token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, UUID.randomUUID().toString(), now,
                now.plusSeconds(seconds), Set.of(scopes));
        Map<String, Object> claims = Map.of("sub", "maya", "aud", List.of(audience), "scope", Set.of(scopes),
                "exp", token.getExpiresAt(), "client_id", personalAgent.getClientId());
        authorizations.save(OAuth2Authorization.withRegisteredClient(personalAgent)
                .principalName("maya")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizedScopes(Set.of(scopes))
                .attribute(java.security.Principal.class.getName(), UsernamePasswordAuthenticationToken.authenticated(
                        "maya", null, AuthorityUtils.createAuthorityList("ROLE_CUSTOMER")))
                .token(token, metadata -> metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, claims))
                .build());
        return token.getTokenValue();
    }

    private static void assertError(MvcResult result, String error) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(result).get("error").asString()).isEqualTo(error);
    }

    private static JWTClaimsSet claims(JsonNode response) throws Exception {
        return SignedJWT.parse(response.get("access_token").asString()).getJWTClaimsSet();
    }

    private static JsonNode json(MvcResult result) throws Exception {
        return JsonMapper.shared().readTree(result.getResponse().getContentAsString());
    }
}
