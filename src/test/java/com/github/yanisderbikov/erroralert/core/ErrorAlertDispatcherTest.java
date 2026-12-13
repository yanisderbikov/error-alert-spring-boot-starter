package com.github.yanisderbikov.erroralert.core;

import com.github.yanisderbikov.erroralert.ErrorAlertHandler;
import com.github.yanisderbikov.erroralert.ErrorEvent;
import com.github.yanisderbikov.erroralert.ErrorEventFilter;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorAlertDispatcherTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));
    private final ErrorEventFactory factory = new ErrorEventFactory("app", "test", "host", clock);
    private final List<ErrorEvent> sent = new ArrayList<>();

    @Test
    void sendsFirstOccurrenceAndSummarisesRepeatsWhenWindowExpires() {
        ErrorAlertDispatcher dispatcher = dispatcher(List.of(), Duration.ofMinutes(10), 0);

        dispatcher.process(event("Order {} failed", "Order 1 failed"));
        clock.advance(Duration.ofMinutes(1));
        dispatcher.process(event("Order {} failed", "Order 2 failed"));
        dispatcher.process(event("Order {} failed", "Order 3 failed"));
        dispatcher.tick();

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).message()).isEqualTo("Order 1 failed");
        assertThat(sent.get(0).isRepeatSummary()).isFalse();

        clock.advance(Duration.ofMinutes(9));
        dispatcher.tick();

        assertThat(sent).hasSize(2);
        ErrorEvent summary = sent.get(1);
        assertThat(summary.repeats()).isEqualTo(2);
        assertThat(summary.message()).isEqualTo("Order 3 failed");
        assertThat(summary.repeatsSince()).isEqualTo(Instant.parse("2026-12-13T10:00:00Z"));
    }

    @Test
    void differentErrorsAreNotMerged() {
        ErrorAlertDispatcher dispatcher = dispatcher(List.of(), Duration.ofMinutes(10), 0);

        dispatcher.process(event("A failed", "A failed"));
        dispatcher.process(event("B failed", "B failed"));

        assertThat(sent).extracting(ErrorEvent::message).containsExactly("A failed", "B failed");
    }

    @Test
    void sameErrorAfterWindowIsSentAgainWithPendingSummaryFirst() {
        ErrorAlertDispatcher dispatcher = dispatcher(List.of(), Duration.ofMinutes(10), 0);

        dispatcher.process(event("X", "X"));
        dispatcher.process(event("X", "X"));
        clock.advance(Duration.ofMinutes(10));
        dispatcher.process(event("X", "X"));

        assertThat(sent).extracting(ErrorEvent::repeats).containsExactly(0, 1, 0);
    }

    @Test
    void zeroWindowDisablesDedup() {
        ErrorAlertDispatcher dispatcher = dispatcher(List.of(), Duration.ZERO, 0);

        dispatcher.process(event("X", "X"));
        dispatcher.process(event("X", "X"));

        assertThat(sent).hasSize(2);
    }

    @Test
    void filterRejectsEvent() {
        ErrorEventFilter noTimeouts = e -> !e.message().contains("timeout");
        ErrorAlertDispatcher dispatcher = dispatcher(List.of(noTimeouts), Duration.ofMinutes(10), 0);

        dispatcher.process(event("read timeout", "read timeout"));
        dispatcher.process(event("boom", "boom"));

        assertThat(sent).extracting(ErrorEvent::message).containsExactly("boom");
    }

    @Test
    void rateLimitDropsExtraAlertsAndReportsThemNextMinute() {
        ErrorAlertDispatcher dispatcher = dispatcher(List.of(), Duration.ofMinutes(10), 2);

        for (int i = 0; i < 5; i++) {
            dispatcher.process(event("err " + i, "err " + i));
        }
        assertThat(sent).hasSize(2);

        clock.advance(Duration.ofMinutes(1));
        dispatcher.tick();

        assertThat(sent).hasSize(3);
        assertThat(sent.get(2).loggerName()).isEqualTo("error-alert");
        assertThat(sent.get(2).message()).contains("3");
    }

    @Test
    void failingHandlerDoesNotStopOthers() {
        List<ErrorEvent> second = new ArrayList<>();
        ErrorAlertHandler failing = e -> {
            throw new IllegalStateException("telegram down");
        };
        ErrorAlertDispatcher dispatcher = new ErrorAlertDispatcher(List.of(failing, second::add), List.of(),
                factory, Duration.ZERO, 0, 10, Duration.ofSeconds(1), clock);

        dispatcher.process(event("X", "X"));

        assertThat(second).hasSize(1);
    }

    @Test
    void queueOverflowIsCountedAndReported() {
        ErrorAlertDispatcher dispatcher = new ErrorAlertDispatcher(List.of(sent::add), List.of(), factory,
                Duration.ZERO, 0, 1, Duration.ofSeconds(1), clock);

        assertThat(dispatcher.submit(event("A", "A"))).isTrue();
        assertThat(dispatcher.submit(event("B", "B"))).isFalse();
        dispatcher.tick();

        assertThat(sent).singleElement().satisfies(e -> assertThat(e.message()).contains("потеряно ошибок — 1"));
    }

    @Test
    void backgroundThreadDeliversAndFlushesSummaryOnClose() throws Exception {
        List<ErrorEvent> received = new CopyOnWriteArrayList<>();
        CountDownLatch first = new CountDownLatch(1);
        ErrorAlertDispatcher dispatcher = new ErrorAlertDispatcher(List.of(e -> {
            received.add(e);
            first.countDown();
        }), List.of(), factory, Duration.ofMinutes(10), 0, 10, Duration.ofSeconds(5), Clock.systemUTC());
        dispatcher.start();

        dispatcher.submit(event("X", "X"));
        assertThat(first.await(5, TimeUnit.SECONDS)).isTrue();
        dispatcher.submit(event("X", "X"));
        dispatcher.close();

        assertThat(received).extracting(ErrorEvent::repeats).containsExactly(0, 1);
    }

    private ErrorAlertDispatcher dispatcher(List<ErrorEventFilter> filters, Duration window, int perMinute) {
        return new ErrorAlertDispatcher(List.of(sent::add), filters, factory, window, perMinute, 100,
                Duration.ofSeconds(1), clock);
    }

    private ErrorEvent event(String pattern, String message) {
        return factory.create(clock.instant(), "ERROR", "com.example.Service", "main", message, pattern,
                null, List.of(), Map.of());
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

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
    }
}
