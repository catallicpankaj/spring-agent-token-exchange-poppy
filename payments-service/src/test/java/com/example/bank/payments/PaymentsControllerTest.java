package com.example.bank.payments;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Checks the authorization_details rules. The jwt() helper skips the decoder, so the iss, aud, exp
 * and act checks are covered by MandateTest and, with real tokens, by AttackDemoIT.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentsControllerTest {

    private static final Map<String, Object> READ_ONLY = Map.of("type", "payment", "actions", List.of("read"));
    private static final Map<String, Object> SEND = Map.of("type", "payment", "actions", List.of("read", "send"),
            "limit", Map.of("currency", "USD", "amount", "500.00"));

    @Autowired
    MockMvc mvc;

    @Test
    void readOnlyMandateCannotSend() throws Exception {
        transfer(List.of(READ_ONLY), "480.00")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("mandate_violation"));
    }

    @Test
    void missingMandateCannotSend() throws Exception {
        transfer(List.of(), "480.00")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("mandate_violation"));
    }

    @Test
    void amountAboveTheLimitIsBlocked() throws Exception {
        transfer(List.of(SEND), "500.01")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("mandate_violation"));
    }

    @Test
    void sendMandateWorksAndTheHeaderIsIgnored() throws Exception {
        transfer(List.of(SEND), "20.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customer").value("maya"));
    }

    @Test
    void noTokenIsA401() throws Exception {
        mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions transfer(List<Map<String, Object>> details, String amount) throws Exception {
        return mvc.perform(post("/transfers")
                .with(jwt().jwt(token -> token.subject("maya").claim("authorization_details", details)))
                .header("X-Customer-Id", "someone-else")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"recipient": "alex@example.com", "amount": %s, "note": "refund"}
                        """.formatted(amount)));
    }
}
