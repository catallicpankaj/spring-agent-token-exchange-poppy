package com.example.bank.agent;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

import com.example.bank.agent.AgentHostProperties.Behavior;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Two small rules about how tools are used in a session. This is a second opinion. The mandate is
 * the control. Turn it off with {@code bank.behavior.enabled=false}.
 */
@Component
class BehaviorMonitor {

    enum Finding {
        NOTHING,
        /** A write right after a read. Often fine, so it only adds a warning for the customer. */
        READ_THEN_WRITE,
        /** Too many list calls in a short time. The call is denied. */
        LIST_BURST
    }

    private final Behavior rules;
    private final Clock clock;
    private final Cache<String, Session> sessions;

    @Autowired
    BehaviorMonitor(AgentHostProperties bank) {
        this(bank.behavior(), Clock.systemUTC());
    }

    BehaviorMonitor(Behavior rules, Clock clock) {
        this.rules = rules;
        this.clock = clock;
        this.sessions = Caffeine.newBuilder().expireAfterAccess(rules.sessionTtl()).maximumSize(100_000).build();
    }

    Finding check(String customer, String personalAgent, BankTool tool) {
        if (!rules.enabled()) {
            return Finding.NOTHING;
        }
        Session session = sessions.get(customer + "|" + personalAgent, key -> new Session());
        synchronized (session) {
            Instant now = clock.instant();
            if (tool == BankTool.SEND_ZELLE) {
                return session.lists.isEmpty() ? Finding.NOTHING : Finding.READ_THEN_WRITE;
            }
            while (!session.lists.isEmpty() && session.lists.peekFirst().isBefore(now.minus(rules.window()))) {
                session.lists.removeFirst();
            }
            session.lists.addLast(now);
            return session.lists.size() > rules.maxListCalls() ? Finding.LIST_BURST : Finding.NOTHING;
        }
    }

    private static class Session {

        final Deque<Instant> lists = new ArrayDeque<>();
    }
}
