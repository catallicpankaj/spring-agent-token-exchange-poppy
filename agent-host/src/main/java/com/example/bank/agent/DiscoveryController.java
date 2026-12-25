package com.example.bank.agent;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The bank's Poppy 1.0 discovery document, and the OpenAPI description it points to.
 * Spring Security serves {@code /.well-known/oauth-protected-resource} (see SecurityConfig).
 */
@RestController
class DiscoveryController {

    private static final Map<String, String> SCOPES = Map.of(
            "transactions:read", "See your recent transactions and transfers. Needed to answer questions about spending",
            "payments:send", "Send money from your checking account with Zelle. Not needed to look at transactions");

    private final AgentHostProperties bank;

    DiscoveryController(AgentHostProperties bank) {
        this.bank = bank;
    }

    @GetMapping("/.well-known/poppy.json")
    Map<String, Object> poppy() {
        return Map.of(
                "protocol_version", "1.0",
                "organization", Map.of("name", "Example Bank", "domain", bank.domain()),
                "auth", Map.of(
                        "issuer", bank.issuer(),
                        "scopes", SCOPES,
                        "scope_hints", Map.of(
                                "transactions:read", Map.of("changes", "none", "personal_data", true),
                                "payments:send", Map.of("changes", "irreversible", "personal_data", true))),
                "apis", List.of(Map.of(
                        "type", "openapi",
                        "url", bank.publicUrl() + "/openapi.json",
                        "description", "Ask the bank's agent about transactions and transfers")));
    }

    @GetMapping("/openapi.json")
    Map<String, Object> openApi() {
        Map<String, Object> flow = Map.of(
                "authorizationUrl", bank.issuer() + "/oauth2/authorize",
                "tokenUrl", bank.issuer() + "/oauth2/token",
                "scopes", SCOPES);
        Map<String, Object> question = Map.of("type", "object", "required", List.of("message"),
                "properties", Map.of("message", Map.of("type", "string")));
        Map<String, Object> operation = Map.of(
                "operationId", "askAgent",
                "summary", "Ask the bank's agent a question",
                "security", List.of(Map.of("bank", List.of("transactions:read"))),
                "requestBody", Map.of("required", true,
                        "content", Map.of("application/json", Map.of("schema", question))),
                "responses", Map.of("200", Map.of("description", "The agent's answer")));
        return Map.of(
                "openapi", "3.1.0",
                "info", Map.of("title", "Example Bank agent API", "version", "1.0"),
                "servers", List.of(Map.of("url", bank.publicUrl())),
                "paths", Map.of("/agent/messages", Map.of("post", operation)),
                "components", Map.of("securitySchemes", Map.of("bank",
                        Map.of("type", "oauth2", "flows", Map.of("authorizationCode", flow)))));
    }
}
