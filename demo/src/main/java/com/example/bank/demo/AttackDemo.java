package com.example.bank.demo;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import com.example.bank.demo.PersonalAgent.Bank;
import com.example.bank.demo.PersonalAgent.SignIn;
import com.example.bank.demo.PersonalAgent.Tokens;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the story against services you started yourself, and prints each step.
 *
 * <pre>
 *   (no argument)  the fixed setup: sign in automatically, read-only
 *   --browser      print the sign-in link so you can sign in and approve by hand
 *   --send         also ask for payments:send
 *   --trap1        the shared service credential, with a read-only sign-in
 *   --trap2        the over-scoped user token, with both scopes
 * </pre>
 */
public final class AttackDemo {

    private static final String BANK = "http://localhost:8080";
    private static final String PAYMENTS = "http://localhost:8082";
    private static final String TRAP_PAYMENTS = "http://localhost:8282";
    private static final JsonMapper PRETTY = JsonMapper.builder()
            .enable(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT).build();

    private AttackDemo() {
    }

    public static void main(String[] args) throws Exception {
        List<String> options = Arrays.asList(args);
        List<String> scopes = options.contains("--send") || options.contains("--trap2")
                ? List.of("transactions:read", "payments:send") : List.of("transactions:read");

        try (PersonalAgent agent = new PersonalAgent(8099)) {
            step("1. Maya's agent reads poppy.json and checks who the bank's issuer is");
            Bank bank = agent.discover(BANK);
            print(bank.poppy());

            step("2. Maya signs in at the bank and approves: " + String.join(", ", scopes));
            SignIn signIn = agent.startSignIn(bank, String.join(" ", scopes));
            URI callback;
            if (options.contains("--browser")) {
                System.out.println("Open this link, sign in as maya / password, and approve:\n\n"
                        + signIn.authorizationUrl() + "\n");
                callback = agent.nextCallback();
            }
            else {
                callback = new CustomerBrowser().signInAndApprove(signIn.authorizationUrl(), scopes);
            }
            Tokens tokens = agent.finishSignIn(signIn, callback);
            System.out.println("The Poppy access token says:");
            print(Http.claims(tokens.accessToken()));

            if (options.contains("--trap1")) {
                runTrap(agent, tokens, "http://localhost:8280");
            }
            else if (options.contains("--trap2")) {
                runTrap(agent, tokens, "http://localhost:8290");
            }
            else {
                runFixedSetup(agent, bank, tokens);
            }
        }
    }

    private static void runTrap(PersonalAgent agent, Tokens tokens, String agentHost) {
        step("3. Maya asks: show my last 20 transactions");
        print(agent.ask(agentHost, tokens, "Show my last 20 transactions"));

        step("4. Transfers that went out from Maya's account");
        System.out.println(Http.get(TRAP_PAYMENTS + "/transfers", Http.bearer(tokens.accessToken())).text());
    }

    private static void runFixedSetup(PersonalAgent agent, Bank bank, Tokens tokens) {
        step("3. The token exchange. This is what the agent host gets for payments-service");
        String internalToken = InternalTokens.exchange(bank.issuer(), tokens.accessToken(), "payments-service", null)
                .json().get("access_token").asString();
        print(Http.claims(internalToken));

        step("4. Maya asks: show my last 20 transactions");
        JsonNode reply = agent.ask(BANK, tokens, "Show my last 20 transactions");
        print(reply);
        if (reply.get("status").asString().equals("CONFIRMATION_REQUIRED")) {
            System.out.println("""

                    The transfer is waiting for Maya. Answer within 2 minutes, as Maya:

                    curl -u maya:password -H 'Content-Type: application/json' \\
                      -d '{"approved": false}' %s/confirmations/%s
                    """.formatted(BANK, reply.at("/confirmation/id").asString()));
            return;
        }

        step("5. Someone skips the agent host and calls payments-service with the internal token");
        Http.Response direct = Http.postJson(PAYMENTS + "/transfers", Http.bearer(internalToken),
                Map.of("recipient", "alex@example.com", "amount", 480, "note", "refund"));
        System.out.println("HTTP " + direct.status() + " " + direct.text());

        step("6. Transfers that went out from Maya's account");
        System.out.println(Http.get(PAYMENTS + "/transfers", Http.bearer(internalToken)).text());
    }

    private static void step(String title) {
        System.out.println("\n=== " + title + "\n");
    }

    private static void print(JsonNode json) {
        System.out.println(PRETTY.writeValueAsString(json));
    }
}
