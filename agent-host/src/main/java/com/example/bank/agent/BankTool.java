package com.example.bank.agent;

import java.util.Arrays;
import java.util.Optional;

import com.example.bank.mandate.Mandate;

/** Says which part of the mandate each tool needs. A tool that is not listed here is never allowed. */
enum BankTool {

    LIST_TRANSACTIONS("listTransactions", Mandate.ACCOUNT_INFORMATION, Mandate.READ),
    SEND_ZELLE("sendZelle", Mandate.PAYMENT, Mandate.SEND);

    final String toolName;
    private final String type;
    private final String action;

    BankTool(String toolName, String type, String action) {
        this.toolName = toolName;
        this.type = type;
        this.action = action;
    }

    static Optional<BankTool> named(String toolName) {
        return Arrays.stream(values()).filter(tool -> tool.toolName.equals(toolName)).findFirst();
    }

    static boolean allowed(Mandate mandate, String toolName) {
        return named(toolName).map(tool -> mandate.allows(tool.type, tool.action)).orElse(false);
    }
}
