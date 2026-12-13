package com.github.yanisderbikov.erroralert.logback;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import com.github.yanisderbikov.erroralert.ErrorAlertMarkers;
import com.github.yanisderbikov.erroralert.ErrorEvent;
import com.github.yanisderbikov.erroralert.core.ErrorAlertDispatcher;
import com.github.yanisderbikov.erroralert.core.ErrorEventFactory;
import org.slf4j.Marker;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Logback-appender на корневом логгере: событие подходящего уровня превращается в {@link ErrorEvent}
 * прямо в потоке, который пишет в лог (чтобы не потерять MDC), и кладётся в очередь диспетчера.
 */
public class ErrorAlertAppender extends AppenderBase<ILoggingEvent> {

    public static final String NAME = "ERROR_ALERT";

    /** Свои логгеры не слушаем: сбой отправки не должен порождать новое уведомление. */
    private static final String OWN_PACKAGE = "com.github.yanisderbikov.erroralert.";
    private static final int MAX_CAUSE_DEPTH = 100;

    private final ErrorAlertDispatcher dispatcher;
    private final ErrorEventFactory eventFactory;
    private final Level minLevel;
    private final List<String> ignoredLoggers;
    private final Set<String> ignoredExceptions;

    public ErrorAlertAppender(ErrorAlertDispatcher dispatcher, ErrorEventFactory eventFactory, Level minLevel,
                              Collection<String> ignoredLoggers, Collection<String> ignoredExceptions) {
        this.dispatcher = dispatcher;
        this.eventFactory = eventFactory;
        this.minLevel = minLevel;
        this.ignoredLoggers = ignoredLoggers == null ? List.of() : List.copyOf(ignoredLoggers);
        this.ignoredExceptions = ignoredExceptions == null ? Set.of() : Set.copyOf(ignoredExceptions);
        setName(NAME);
    }

    @Override
    protected void append(ILoggingEvent event) {
        try {
            if (shouldSkip(event)) {
                return;
            }
            dispatcher.submit(toErrorEvent(event));
        } catch (RuntimeException e) {
            // Appender не должен ронять вызывающий код; addError уходит в статус Logback, а не в лог
            addError("Failed to capture error event", e);
        }
    }

    private boolean shouldSkip(ILoggingEvent event) {
        if (!event.getLevel().isGreaterOrEqual(minLevel) || dispatcher.isDispatcherThread()) {
            return true;
        }
        String logger = event.getLoggerName();
        if (logger != null && (logger.startsWith(OWN_PACKAGE) || ignoredLoggers.stream().anyMatch(logger::startsWith))) {
            return true;
        }
        return hasNoAlertMarker(event) || hasIgnoredException(event.getThrowableProxy());
    }

    private static boolean hasNoAlertMarker(ILoggingEvent event) {
        List<Marker> markers = event.getMarkerList();
        if (markers == null) {
            return false;
        }
        for (Marker marker : markers) {
            if (marker != null && marker.contains(ErrorAlertMarkers.NO_ALERT.getName())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasIgnoredException(IThrowableProxy proxy) {
        if (ignoredExceptions.isEmpty()) {
            return false;
        }
        for (int depth = 0; proxy != null && depth < MAX_CAUSE_DEPTH; depth++, proxy = proxy.getCause()) {
            if (ignoredExceptions.contains(proxy.getClassName())) {
                return true;
            }
        }
        return false;
    }

    private ErrorEvent toErrorEvent(ILoggingEvent event) {
        IThrowableProxy proxy = event.getThrowableProxy();
        ErrorEvent.ExceptionInfo exception = null;
        List<String> rootFrames = List.of();
        if (proxy != null) {
            IThrowableProxy root = proxy;
            for (int depth = 0; root.getCause() != null && depth < MAX_CAUSE_DEPTH; depth++) {
                root = root.getCause();
            }
            exception = new ErrorEvent.ExceptionInfo(proxy.getClassName(), proxy.getMessage(),
                    root.getClassName(), root.getMessage(), ThrowableProxyUtil.asString(proxy));
            rootFrames = topFrames(root);
        }
        return eventFactory.create(Instant.ofEpochMilli(event.getTimeStamp()), event.getLevel().toString(),
                event.getLoggerName(), event.getThreadName(), event.getFormattedMessage(), event.getMessage(),
                exception, rootFrames, event.getMDCPropertyMap());
    }

    private static List<String> topFrames(IThrowableProxy proxy) {
        StackTraceElementProxy[] frames = proxy.getStackTraceElementProxyArray();
        List<String> result = new ArrayList<>();
        if (frames != null) {
            for (int i = 0; i < Math.min(5, frames.length); i++) {
                result.add(frames[i].getSTEAsString());
            }
        }
        return result;
    }
}
