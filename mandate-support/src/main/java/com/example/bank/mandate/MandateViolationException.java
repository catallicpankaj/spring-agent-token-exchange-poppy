package com.example.bank.mandate;

/** The token is genuine, but it does not allow what the caller asked for. */
public class MandateViolationException extends RuntimeException {

    public MandateViolationException(String message) {
        super(message);
    }
}
