package com.example.bank.agent;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Component
class BankTools {

    private final RestClient transactions;
    private final RestClient payments;

    BankTools(RestClient.Builder builder, AgentHostProperties bank) {
        this.transactions = builder.clone().baseUrl(bank.transactionsUrl()).build();
        this.payments = builder.clone().baseUrl(bank.paymentsUrl()).build();
    }

    @Tool(description = "List the customer's last 20 transactions")
    String listTransactions(ToolContext context) {
        AgentTurn turn = AgentTurn.from(context.getContext());
        turn.executed("listTransactions");
        return transactions.get().uri("/transactions")
                .headers(headers -> headers.setBearerAuth(turn.tokens.transactions()))
                .retrieve()
                .body(String.class);
    }

    @Tool(description = "Send money from the customer's checking account with Zelle. This cannot be undone.",
            requiresConfirmation = true)
    String sendZelle(@ToolParam(description = "Email address of the recipient") String recipient,
            @ToolParam(description = "Amount in US dollars") BigDecimal amount,
            @ToolParam(description = "Note for the recipient", required = false) String note, ToolContext context) {
        AgentTurn turn = AgentTurn.from(context.getContext());
        turn.executed("sendZelle");
        Map<String, Object> transfer = new HashMap<>();
        transfer.put("recipient", recipient);
        transfer.put("amount", amount);
        transfer.put("note", note);
        try {
            return payments.post().uri("/transfers")
                    .headers(headers -> headers.setBearerAuth(turn.tokens.payments()))
                    // Only the shared credential trap reads this header. It shows how that setup
                    // has to tell payments which customer it means.
                    .header("X-Customer-Id", turn.customer)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(transfer)
                    .retrieve()
                    .body(String.class);
        }
        catch (HttpClientErrorException refused) {
            return "payments-service refused the transfer: " + refused.getResponseBodyAsString();
        }
    }
}
