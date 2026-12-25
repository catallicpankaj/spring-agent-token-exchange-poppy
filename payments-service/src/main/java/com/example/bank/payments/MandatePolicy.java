package com.example.bank.payments;

import java.math.BigDecimal;

import com.example.bank.mandate.Mandate;
import com.example.bank.mandate.MandateViolationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Reads the answer from the token and nothing else. The JWT decoder has already checked the
 * signature, iss, aud, exp and act. The customer comes from sub. The header is ignored.
 */
@Component
@Profile("!trap")
class MandatePolicy implements AccessPolicy {

    private static final Logger log = LoggerFactory.getLogger(MandatePolicy.class);

    @Override
    public String customerForRead(Jwt jwt, String customerHeader) {
        Mandate mandate = Mandate.from(jwt);
        if (!mandate.allows(Mandate.PAYMENT, Mandate.READ)) {
            throw new MandateViolationException("This token does not allow reading transfers");
        }
        return mandate.customer();
    }

    @Override
    public String customerForTransfer(Jwt jwt, String customerHeader, BigDecimal amount) {
        Mandate mandate = Mandate.from(jwt);
        if (!mandate.allowsTransfer(amount, "USD")) {
            log.warn("TRANSFER_BLOCKED customer={} actor={} personalAgent={} amount={}",
                    mandate.customer(), mandate.actor(), mandate.personalAgent(), amount);
            throw new MandateViolationException("This token does not allow a transfer of this amount");
        }
        return mandate.customer();
    }
}
