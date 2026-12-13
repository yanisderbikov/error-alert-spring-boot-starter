package com.github.yanisderbikov.erroralert;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * Ошибка из лога в виде, не зависящем от Logback: её получают {@link ErrorAlertHandler} и {@link ErrorEventFilter}.
 *
 * @param timestamp    когда записано событие
 * @param level        уровень: ERROR, WARN...
 * @param loggerName   имя логгера, обычно класс
 * @param threadName   поток, в котором писали в лог
 * @param message      сообщение с подставленными аргументами
 * @param exception    исключение или {@code null}
 * @param mdc          MDC на момент записи (requestId, userId...), отсортирован по ключу
 * @param fingerprint  отпечаток для склейки одинаковых ошибок
 * @param application  имя приложения ({@code error-alert.application-name} или {@code spring.application.name})
 * @param environment  окружение ({@code error-alert.environment} или активные профили), может быть {@code null}
 * @param host         имя хоста
 * @param repeats      0 для первого события; для сводки — сколько раз ошибка повторилась после него
 * @param repeatsSince начало окна склейки для сводки, иначе {@code null}
 */
public record ErrorEvent(
        Instant timestamp,
        String level,
        String loggerName,
        String threadName,
        String message,
        ExceptionInfo exception,
        Map<String, String> mdc,
        String fingerprint,
        String application,
        String environment,
        String host,
        int repeats,
        Instant repeatsSince) {

    public ErrorEvent {
        mdc = mdc == null || mdc.isEmpty() ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(mdc));
    }

    public boolean hasException() {
        return exception != null;
    }

    /** Сводка «повторилось ещё N раз» вместо самой ошибки. */
    public boolean isRepeatSummary() {
        return repeats > 0;
    }

    public ErrorEvent asRepeatSummary(int repeats, Instant since) {
        return new ErrorEvent(timestamp, level, loggerName, threadName, message, exception, mdc, fingerprint,
                application, environment, host, repeats, since);
    }

    /**
     * @param className          полное имя класса исключения
     * @param message            его сообщение, может быть {@code null}
     * @param rootCauseClassName класс самой глубокой причины (совпадает с className, если причин нет)
     * @param rootCauseMessage   сообщение самой глубокой причины
     * @param stackTrace         полный стектрейс с цепочкой Caused by
     */
    public record ExceptionInfo(
            String className,
            String message,
            String rootCauseClassName,
            String rootCauseMessage,
            String stackTrace) {

        public boolean hasDistinctRootCause() {
            return !className.equals(rootCauseClassName)
                    || (message == null ? rootCauseMessage != null : !message.equals(rootCauseMessage));
        }
    }
}
