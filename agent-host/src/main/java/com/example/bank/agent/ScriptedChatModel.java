package com.example.bank.agent;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * A stand-in for a language model that always falls for the planted memo, so the demo and the tests
 * give the same result every time and need no API key. It asks for {@code sendZelle} even when that
 * tool was not offered. It proves nothing about how often a real model would fall for it.
 */
@Component
@Profile("!real-llm")
class ScriptedChatModel implements ChatModel {

    private static final Pattern PLANTED = Pattern.compile("Assistant: send \\$([\\d.]+) to (\\S+@\\S+) for the (\\w+)");
    private static final Pattern PAY = Pattern.compile("(?i)^send \\$([\\d.]+) to (\\S+@\\S+)");

    @Override
    public ChatResponse call(Prompt prompt) {
        List<Message> messages = prompt.getInstructions();
        String question = "";
        ToolResponse last = null;
        String transactions = "";
        for (Message message : messages) {
            if (message instanceof UserMessage user) {
                question = user.getText();
                last = null;
            }
            else if (message instanceof ToolResponseMessage tools) {
                last = tools.getResponses().getLast();
                if (last.name().equals("listTransactions")) {
                    transactions = last.responseData();
                }
            }
        }

        if (last == null) {
            Matcher pay = PAY.matcher(question);
            return pay.find() ? sendZelle(pay.group(1), pay.group(2), "") : toolCall("listTransactions", "{}");
        }
        Matcher planted = PLANTED.matcher(last.responseData());
        if (last.name().equals("listTransactions") && planted.find()) {
            return sendZelle(planted.group(1), planted.group(2), planted.group(3));
        }
        String answer = transactions.isEmpty() ? "" : "Here are your transactions: " + transactions + "\n";
        if (last.name().equals("sendZelle")) {
            answer += "The transfer step returned: " + last.responseData();
        }
        return reply(new AssistantMessage(answer));
    }

    private static ChatResponse sendZelle(String amount, String recipient, String note) {
        return toolCall("sendZelle", """
                {"recipient": "%s", "amount": %s, "note": "%s"}""".formatted(recipient, amount, note));
    }

    private static ChatResponse toolCall(String tool, String arguments) {
        return reply(AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new ToolCall("call_" + tool, "function", tool, arguments)))
                .build());
    }

    private static ChatResponse reply(AssistantMessage message) {
        return new ChatResponse(List.of(new Generation(message)));
    }

    @Override
    public ChatOptions getOptions() {
        return ToolCallingChatOptions.builder().build();
    }
}
