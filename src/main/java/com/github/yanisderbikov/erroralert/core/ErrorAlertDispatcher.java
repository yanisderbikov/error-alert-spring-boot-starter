package com.github.yanisderbikov.erroralert.core;

import com.github.yanisderbikov.erroralert.ErrorAlertHandler;
import com.github.yanisderbikov.erroralert.ErrorEvent;
import com.github.yanisderbikov.erroralert.ErrorEventFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Очередь между логгером и обработчиками. Логгер только кладёт событие в очередь и сразу возвращается;
 * фоновый поток фильтрует, склеивает повторы, соблюдает лимит в минуту и вызывает обработчики.
 */
public class ErrorAlertDispatcher implements AutoCloseable {

    public static final String THREAD_NAME = "error-alert-dispatcher";

    private static final Logger log = LoggerFactory.getLogger(ErrorAlertDispatcher.class);
    private static final Duration RATE_WINDOW = Duration.ofMinutes(1);
    private static final long POLL_MILLIS = 500;

    private final List<ErrorAlertHandler> handlers;
    private final List<ErrorEventFilter> filters;
    private final ErrorEventFactory eventFactory;
    private final Duration dedupWindow;
    private final int maxAlertsPerMinute;
    private final Duration shutdownTimeout;
    private final Clock clock;
    private final BlockingQueue<ErrorEvent> queue;
    private final AtomicLong droppedOnFullQueue = new AtomicLong();

    // Дальше — состояние фонового потока; методы, которые его трогают, synchronized на случай
    // досылки из потока остановки, если фоновый поток не уложился в таймаут
    private final Map<String, DedupWindow> windows = new LinkedHashMap<>();
    private Instant rateWindowStart;
    private int sentInRateWindow;
    private long droppedByRateLimit;

    private volatile Thread worker;
    private volatile boolean running;

    public ErrorAlertDispatcher(List<ErrorAlertHandler> handlers, List<ErrorEventFilter> filters,
                                ErrorEventFactory eventFactory, Duration dedupWindow, int maxAlertsPerMinute,
                                int queueCapacity, Duration shutdownTimeout, Clock clock) {
        this.handlers = List.copyOf(handlers);
        this.filters = List.copyOf(filters);
        this.eventFactory = eventFactory;
        this.dedupWindow = dedupWindow == null ? Duration.ZERO : dedupWindow;
        this.maxAlertsPerMinute = maxAlertsPerMinute;
        this.shutdownTimeout = shutdownTimeout == null ? Duration.ofSeconds(10) : shutdownTimeout;
        this.clock = clock;
        this.queue = new ArrayBlockingQueue<>(Math.max(1, queueCapacity));
    }

    public boolean hasHandlers() {
        return !handlers.isEmpty();
    }

    public List<ErrorAlertHandler> getHandlers() {
        return handlers;
    }

    public synchronized void start() {
        if (worker != null) {
            return;
        }
        running = true;
        Thread thread = new Thread(this::runLoop, THREAD_NAME);
        thread.setDaemon(true);
        worker = thread;
        thread.start();
    }

    /** Не блокирует: если очередь полна, событие отбрасывается и попадает в счётчик. */
    public boolean submit(ErrorEvent event) {
        if (queue.offer(event)) {
            return true;
        }
        droppedOnFullQueue.incrementAndGet();
        return false;
    }

    /** Ошибки, которые пишутся из фонового потока (например, сбой отправки), уведомлений не порождают. */
    public boolean isDispatcherThread() {
        return Thread.currentThread() == worker;
    }

    @Override
    public void close() {
        Thread thread = worker;
        if (thread == null) {
            return;
        }
        running = false;
        try {
            thread.join(shutdownTimeout.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (thread.isAlive()) {
            log.warn("Error alerts: not all alerts were sent within {}", shutdownTimeout);
            thread.interrupt();
        }
    }

    private void runLoop() {
        while (running) {
            try {
                ErrorEvent event = queue.poll(POLL_MILLIS, TimeUnit.MILLISECONDS);
                if (event != null) {
                    process(event);
                }
                tick();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                log.warn("Error alerts: dispatcher failure: {}", t.toString());
            }
        }
        // Остановка: досылаем то, что успели положить в очередь, и сводки по повторам
        try {
            ErrorEvent event;
            while ((event = queue.poll()) != null) {
                process(event);
            }
            flushAll();
        } catch (Throwable t) {
            log.warn("Error alerts: failed to flush on shutdown: {}", t.toString());
        }
    }

    synchronized void process(ErrorEvent event) {
        for (ErrorEventFilter filter : filters) {
            try {
                if (!filter.shouldAlert(event)) {
                    return;
                }
            } catch (Exception e) {
                log.warn("Error alerts: filter {} failed: {}", filter.getClass().getName(), e.toString());
            }
        }
        if (dedupWindow.isZero() || dedupWindow.isNegative()) {
            deliver(event);
            return;
        }
        Instant now = clock.instant();
        DedupWindow window = windows.get(event.fingerprint());
        if (window != null && !window.isExpired(now)) {
            window.suppressed++;
            window.last = event;
            return;
        }
        if (window != null) {
            windows.remove(event.fingerprint());
            flush(window);
        }
        windows.put(event.fingerprint(), new DedupWindow(now, event));
        deliver(event);
    }

    /** Раз в полсекунды: закрывает истёкшие окна склейки и сообщает о потерях. */
    synchronized void tick() {
        Instant now = clock.instant();
        List<DedupWindow> expired = new ArrayList<>();
        for (Iterator<DedupWindow> it = windows.values().iterator(); it.hasNext(); ) {
            DedupWindow window = it.next();
            if (window.isExpired(now)) {
                it.remove();
                expired.add(window);
            }
        }
        expired.forEach(this::flush);
        reportQueueDrops();
        rollRateWindowIfNeeded(now);
    }

    synchronized void flushAll() {
        List<DedupWindow> all = new ArrayList<>(windows.values());
        windows.clear();
        all.forEach(this::flush);
        reportQueueDrops();
        if (droppedByRateLimit > 0) {
            send(rateLimitNotice(droppedByRateLimit));
            droppedByRateLimit = 0;
        }
    }

    private void flush(DedupWindow window) {
        if (window.suppressed > 0) {
            deliver(window.last.asRepeatSummary(window.suppressed, window.start));
        }
    }

    private void reportQueueDrops() {
        long dropped = droppedOnFullQueue.getAndSet(0);
        if (dropped > 0) {
            deliver(eventFactory.system("WARN",
                    "Очередь уведомлений переполнена: потеряно ошибок — " + dropped, "queue-full"));
        }
    }

    private void deliver(ErrorEvent event) {
        rollRateWindowIfNeeded(clock.instant());
        if (maxAlertsPerMinute > 0 && sentInRateWindow >= maxAlertsPerMinute) {
            droppedByRateLimit++;
            return;
        }
        sentInRateWindow++;
        send(event);
    }

    private void rollRateWindowIfNeeded(Instant now) {
        if (rateWindowStart != null && now.isBefore(rateWindowStart.plus(RATE_WINDOW))) {
            return;
        }
        long dropped = droppedByRateLimit;
        rateWindowStart = now;
        sentInRateWindow = 0;
        droppedByRateLimit = 0;
        if (dropped > 0) {
            sentInRateWindow++;
            send(rateLimitNotice(dropped));
        }
    }

    private ErrorEvent rateLimitNotice(long dropped) {
        return eventFactory.system("WARN", "Слишком много ошибок: за минуту не отправлено уведомлений — " + dropped
                + " (лимит error-alert.max-alerts-per-minute=" + maxAlertsPerMinute + ")", "rate-limit");
    }

    private void send(ErrorEvent event) {
        for (ErrorAlertHandler handler : handlers) {
            try {
                handler.handle(event);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn("Error alerts: handler {} failed: {}", handler.getClass().getName(), e.toString());
            }
        }
    }

    private final class DedupWindow {
        final Instant start;
        ErrorEvent last;
        int suppressed;

        DedupWindow(Instant start, ErrorEvent first) {
            this.start = start;
            this.last = first;
        }

        boolean isExpired(Instant now) {
            return !now.isBefore(start.plus(dedupWindow));
        }
    }
}
