package com.example.bank.demo;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Does the token exchange outside the agent host. The demo uses it to show you an internal token.
 * The tests use it to play an attacker who has such a token and skips the agent host.
 */
final class InternalTokens {

    private static final String ACCESS_TOKEN = "urn:ietf:params:oauth:token-type:access_token";
    private static final String AGENT_HOST = Http.basic("agent-host", "agent-host-secret");

    private InternalTokens() {
    }

    static String actorToken(String issuer) {
        return Http.postForm(issuer + "/oauth2/token", AGENT_HOST, Map.of("grant_type", "client_credentials"))
                .json().get("access_token").asString();
    }

    static Http.Response exchange(String issuer, String poppyToken, String audience, String scope) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "urn:ietf:params:oauth:grant-type:token-exchange");
        form.put("subject_token", poppyToken);
        form.put("subject_token_type", ACCESS_TOKEN);
        form.put("actor_token", actorToken(issuer));
        form.put("actor_token_type", ACCESS_TOKEN);
        form.put("audience", audience);
        if (scope != null) {
            form.put("scope", scope);
        }
        return Http.postForm(issuer + "/oauth2/token", AGENT_HOST, form);
    }
}
