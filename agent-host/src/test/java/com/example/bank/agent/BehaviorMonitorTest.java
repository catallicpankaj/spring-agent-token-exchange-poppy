package com.example.bank.agent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import com.example.bank.agent.AgentHostProperties.Behavior;
import com.example.bank.agent.BehaviorMonitor.Finding;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BehaviorMonitorTest {

    private Instant now = Instant.parse("2026-12-23T10:00:00Z");

    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private final BehaviorMonitor monitor = monitor(true);

    @Test
    void flagsAWriteAfterARead() {
        assertThat(check(BankTool.LIST_TRANSACTIONS)).isEqualTo(Finding.NOTHING);
        assertThat(check(BankTool.SEND_ZELLE)).isEqualTo(Finding.READ_THEN_WRITE);
    }

    @Test
    void aWriteOnItsOwnIsFine() {
        assertThat(check(BankTool.SEND_ZELLE)).isEqualTo(Finding.NOTHING);
    }

    @Test
    void sessionsDoNotMix() {
        check(BankTool.LIST_TRANSACTIONS);
        assertThat(monitor.check("omar", "agent", BankTool.SEND_ZELLE)).isEqualTo(Finding.NOTHING);
    }

    @Test
    void flagsABurstOfListCalls() {
        for (int i = 0; i < 3; i++) {
            assertThat(check(BankTool.LIST_TRANSACTIONS)).isEqualTo(Finding.NOTHING);
        }
        assertThat(check(BankTool.LIST_TRANSACTIONS)).isEqualTo(Finding.LIST_BURST);
    }

    /** What the rules cannot catch: an attacker who waits. */
    @Test
    void missesSlowListCalls() {
        for (int i = 0; i < 20; i++) {
            assertThat(check(BankTool.LIST_TRANSACTIONS)).isEqualTo(Finding.NOTHING);
            now = now.plusSeconds(30);
        }
    }

    @Test
    void canBeTurnedOff() {
        BehaviorMonitor off = monitor(false);
        off.check("maya", "agent", BankTool.LIST_TRANSACTIONS);
        assertThat(off.check("maya", "agent", BankTool.SEND_ZELLE)).isEqualTo(Finding.NOTHING);
    }

    private Finding check(BankTool tool) {
        return monitor.check("maya", "agent", tool);
    }

    private BehaviorMonitor monitor(boolean enabled) {
        return new BehaviorMonitor(new Behavior(enabled, 3, Duration.ofMinutes(1), Duration.ofMinutes(10)), clock);
    }
}
