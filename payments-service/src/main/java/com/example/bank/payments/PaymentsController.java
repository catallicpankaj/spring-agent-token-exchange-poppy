package com.example.bank.payments;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.example.bank.mandate.MandateViolationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PaymentsController {

    private static final Logger log = LoggerFactory.getLogger(PaymentsController.class);
    private static final String CUSTOMER_HEADER = "X-Customer-Id";

    private final AccessPolicy policy;
    private final List<Transfer> transfers = new CopyOnWriteArrayList<>();

    PaymentsController(AccessPolicy policy) {
        this.policy = policy;
    }

    @GetMapping("/transfers")
    List<Transfer> transfers(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = CUSTOMER_HEADER, required = false) String customerHeader) {
        String customer = policy.customerForRead(jwt, customerHeader);
        return transfers.stream().filter(transfer -> transfer.customer().equals(customer)).toList();
    }

    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    Transfer send(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = CUSTOMER_HEADER, required = false) String customerHeader,
            @RequestBody Transfer.Request request) {
        String customer = policy.customerForTransfer(jwt, customerHeader, request.amount());
        Transfer transfer = new Transfer(UUID.randomUUID().toString(), customer, request.recipient(),
                request.amount(), request.note());
        transfers.add(transfer);
        log.info("TRANSFER_SENT customer={} recipient={} amount={}", customer, request.recipient(), request.amount());
        return transfer;
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.FORBIDDEN)
    Map<String, String> onViolation(MandateViolationException violation) {
        return Map.of("error", "mandate_violation", "message", violation.getMessage());
    }
}
