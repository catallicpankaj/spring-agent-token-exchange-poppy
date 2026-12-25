package com.example.bank.agent;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.springframework.stereotype.Component;

/** Keeps paused turns on the server, so nobody outside can change the call that gets approved. */
@Component
class PendingConfirmations {

    /** Shorter than the 5 minutes an internal token lives, because the resumed call uses that token. */
    private final Cache<String, AgentTurn> turns = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(2))
            .maximumSize(10_000)
            .build();

    String add(AgentTurn turn) {
        String id = UUID.randomUUID().toString();
        turns.put(id, turn);
        return id;
    }

    Map<String, AgentTurn> of(String customer) {
        return turns.asMap().entrySet().stream()
                .filter(entry -> entry.getValue().customer.equals(customer))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Hands out a turn once. A second answer for the same id finds nothing, so no transfer runs twice. */
    Optional<AgentTurn> take(String id, String customer) {
        AgentTurn turn = turns.getIfPresent(id);
        boolean taken = turn != null && turn.customer.equals(customer) && turns.asMap().remove(id, turn);
        return taken ? Optional.of(turn) : Optional.empty();
    }
}
