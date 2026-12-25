package com.example.bank.agent;

import java.security.Principal;
import java.util.List;
import java.util.Map;

import com.example.bank.agent.AgentService.AgentReply;
import com.example.bank.agent.AgentService.Confirmation;
import com.example.bank.mandate.MandateViolationException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AgentController {

    private final AgentService agent;
    private final PendingConfirmations pending;

    AgentController(AgentService agent, PendingConfirmations pending) {
        this.agent = agent;
        this.pending = pending;
    }

    /** Called by the customer's personal agent, with its Poppy access token. */
    @PostMapping("/agent/messages")
    AgentReply ask(@AuthenticationPrincipal Jwt poppyToken, @RequestBody Question question) {
        return agent.ask(poppyToken, question.message());
    }

    /**
     * The next two are for the customer, signed in to the bank directly. They do not accept a Poppy
     * token. If they did, the personal agent could approve its own transfer.
     */
    @GetMapping("/confirmations")
    List<Confirmation> confirmations(Principal customer) {
        return pending.of(customer.getName()).entrySet().stream()
                .map(entry -> Confirmation.of(entry.getKey(), entry.getValue()))
                .toList();
    }

    @PostMapping("/confirmations/{id}")
    ResponseEntity<AgentReply> decide(@PathVariable String id, @RequestBody Decision decision, Principal customer) {
        return ResponseEntity.of(agent.resume(id, customer.getName(), decision.approved()));
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.FORBIDDEN)
    Map<String, String> onViolation(MandateViolationException violation) {
        return Map.of("error", "mandate_violation", "message", violation.getMessage());
    }

    record Question(String message) {
    }

    record Decision(boolean approved) {
    }
}
