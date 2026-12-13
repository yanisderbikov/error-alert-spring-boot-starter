package com.github.yanisderbikov.erroralert.core;

import com.github.yanisderbikov.erroralert.ErrorEvent;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Собирает {@link ErrorEvent}: подставляет приложение, окружение и хост, считает отпечаток. */
public class ErrorEventFactory {

    /** Сколько верхних строк стека корневой причины входит в отпечаток. */
    static final int FINGERPRINT_FRAMES = 5;

    private final String application;
    private final String environment;
    private final String host;
    private final Clock clock;

    public ErrorEventFactory(String application, String environment, String host, Clock clock) {
        this.application = application;
        this.environment = environment;
        this.host = host;
        this.clock = clock;
    }

    /**
     * @param messagePattern  сообщение до подстановки аргументов ({@code "Order {} failed"}): одна и та же
     *                        строка лога с разными аргументами склеивается в один отпечаток
     * @param rootCauseFrames верхние строки стека корневой причины
     */
    public ErrorEvent create(Instant timestamp, String level, String loggerName, String threadName,
                             String message, String messagePattern, ErrorEvent.ExceptionInfo exception,
                             List<String> rootCauseFrames, Map<String, String> mdc) {
        String fingerprint = fingerprint(loggerName, messagePattern, exception, rootCauseFrames);
        return new ErrorEvent(timestamp, level, loggerName, threadName, message, exception, mdc, fingerprint,
                application, environment, host, 0, null);
    }

    /** Событие из готового исключения, без Logback: например, падение при старте. */
    public ErrorEvent fromThrowable(String level, String loggerName, String message, Throwable throwable) {
        Throwable root = rootCause(throwable);
        List<String> frames = new ArrayList<>();
        StackTraceElement[] trace = root.getStackTrace();
        for (int i = 0; i < Math.min(FINGERPRINT_FRAMES, trace.length); i++) {
            frames.add(trace[i].toString());
        }
        return create(clock.instant(), level, loggerName, Thread.currentThread().getName(), message, message,
                exceptionInfo(throwable), frames, Map.of());
    }

    /** Служебное сообщение самого стартера (лимиты, переполнение очереди). */
    public ErrorEvent system(String level, String message, String key) {
        return new ErrorEvent(clock.instant(), level, "error-alert", Thread.currentThread().getName(), message,
                null, Map.of(), "error-alert:" + key, application, environment, host, 0, null);
    }

    public static ErrorEvent.ExceptionInfo exceptionInfo(Throwable throwable) {
        Throwable root = rootCause(throwable);
        StringWriter stack = new StringWriter();
        throwable.printStackTrace(new PrintWriter(stack));
        return new ErrorEvent.ExceptionInfo(throwable.getClass().getName(), throwable.getMessage(),
                root.getClass().getName(), root.getMessage(), stack.toString());
    }

    static Throwable rootCause(Throwable throwable) {
        Throwable root = throwable;
        // Ограничение на случай зацикленной цепочки причин
        for (int depth = 0; root.getCause() != null && root.getCause() != root && depth < 100; depth++) {
            root = root.getCause();
        }
        return root;
    }

    static String fingerprint(String loggerName, String messagePattern, ErrorEvent.ExceptionInfo exception,
                              List<String> rootCauseFrames) {
        StringBuilder key = new StringBuilder().append(loggerName).append('|').append(messagePattern);
        if (exception != null) {
            key.append('|').append(exception.className()).append('|').append(exception.rootCauseClassName());
            if (rootCauseFrames != null) {
                rootCauseFrames.stream().limit(FINGERPRINT_FRAMES).forEach(f -> key.append('|').append(f));
            }
        }
        return UUID.nameUUIDFromBytes(key.toString().getBytes(StandardCharsets.UTF_8)).toString();
    }

    public static String resolveHost() {
        String fromEnv = System.getenv("HOSTNAME");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "unknown";
        }
    }
}
