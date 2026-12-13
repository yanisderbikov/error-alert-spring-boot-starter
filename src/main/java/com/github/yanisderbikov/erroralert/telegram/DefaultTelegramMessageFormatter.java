package com.github.yanisderbikov.erroralert.telegram;

import com.github.yanisderbikov.erroralert.ErrorEvent;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.stream.Collectors;

import static com.github.yanisderbikov.erroralert.telegram.TelegramHtml.escape;

/**
 * Вид уведомления по умолчанию:
 * <pre>
 * 🔴 my-service · prod
 * ERROR c.e.o.OrderService
 *
 * Не удалось оплатить заказ 42
 *
 * IllegalStateException: payment declined
 * ↳ SocketTimeoutException: Read timed out
 * [стектрейс]
 *
 * 🕒 2026-12-13 10:15:42 UTC · 🖥 host · 🧵 http-nio-8080-exec-3
 * requestId=abc, userId=7
 * </pre>
 * Сводка о повторах приходит без стектрейса: он уже был в первом сообщении.
 */
public class DefaultTelegramMessageFormatter implements TelegramMessageFormatter {

    private static final int MAX_MESSAGE = 1000;
    private static final int MAX_EXCEPTION_MESSAGE = 300;
    private static final int MAX_MDC = 300;
    /** Запас на перенос строк и обрезку внутри стектрейса. */
    private static final int RESERVE = 64;

    private final int maxStackTraceLines;
    private final DateTimeFormatter timeFormat;
    private final DateTimeFormatter shortTimeFormat;
    private final String zoneLabel;

    public DefaultTelegramMessageFormatter(int maxStackTraceLines, ZoneId zone) {
        this.maxStackTraceLines = maxStackTraceLines;
        this.timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone);
        this.shortTimeFormat = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(zone);
        this.zoneLabel = zone.getId().equals("Z") ? "UTC" : zone.getId();
    }

    @Override
    public String format(ErrorEvent event) {
        String head = head(event);
        String footer = footer(event);
        String stack = "";
        if (event.hasException() && !event.isRepeatSummary() && maxStackTraceLines > 0) {
            int budget = TelegramHtml.MAX_MESSAGE_LENGTH - TelegramHtml.visibleLength(head)
                    - TelegramHtml.visibleLength(footer) - RESERVE;
            stack = stackTrace(event.exception().stackTrace(), budget);
        }
        return head + stack + footer;
    }

    private String head(ErrorEvent event) {
        StringBuilder sb = new StringBuilder();
        sb.append(icon(event)).append(" <b>").append(escape(event.application())).append("</b>");
        if (event.environment() != null && !event.environment().isBlank()) {
            sb.append(" · ").append(escape(event.environment()));
        }
        sb.append('\n');
        if (event.isRepeatSummary()) {
            sb.append("🔁 <b>Повторилось ещё ").append(event.repeats()).append(' ').append(times(event.repeats()))
                    .append("</b> с ").append(shortTimeFormat.format(event.repeatsSince())).append(' ')
                    .append(zoneLabel).append('\n');
        }
        sb.append("<b>").append(escape(event.level())).append("</b> <code>")
                .append(escape(abbreviate(event.loggerName()))).append("</code>\n");
        if (event.message() != null && !event.message().isBlank()) {
            sb.append('\n').append(escape(truncate(event.message(), MAX_MESSAGE))).append('\n');
        }
        if (event.hasException()) {
            ErrorEvent.ExceptionInfo ex = event.exception();
            sb.append('\n').append(exceptionLine("", ex.className(), ex.message()));
            if (ex.hasDistinctRootCause()) {
                sb.append(exceptionLine("↳ ", ex.rootCauseClassName(), ex.rootCauseMessage()));
            }
        }
        return sb.toString();
    }

    private String footer(ErrorEvent event) {
        StringBuilder sb = new StringBuilder("\n🕒 ")
                .append(timeFormat.format(event.timestamp() == null ? Instant.now() : event.timestamp()))
                .append(' ').append(zoneLabel);
        if (event.host() != null) {
            sb.append(" · 🖥 ").append(escape(event.host()));
        }
        if (event.threadName() != null) {
            sb.append(" · 🧵 ").append(escape(event.threadName()));
        }
        if (!event.mdc().isEmpty()) {
            sb.append('\n').append(escape(truncate(mdc(event.mdc()), MAX_MDC)));
        }
        return sb.toString();
    }

    private static String exceptionLine(String prefix, String className, String message) {
        StringBuilder sb = new StringBuilder(prefix).append("<b>").append(escape(simpleName(className))).append("</b>");
        if (message != null && !message.isBlank()) {
            sb.append(": ").append(escape(truncate(message, MAX_EXCEPTION_MESSAGE)));
        }
        return sb.append('\n').toString();
    }

    /** Строки стека без заголовка исключения (он уже есть выше), пока влезают в бюджет. */
    private String stackTrace(String stackTrace, int budget) {
        if (stackTrace == null || budget <= 0) {
            return "";
        }
        String[] lines = stackTrace.replace("\r", "").split("\n");
        int first = 0;
        while (first < lines.length && !isFrame(lines[first])) {
            first++;
        }
        StringBuilder sb = new StringBuilder();
        int used = 0;
        int shown = 0;
        int i = first;
        for (; i < lines.length && shown < maxStackTraceLines; i++) {
            String line = lines[i].replace("\t", "  ");
            if (used + line.length() + 1 > budget) {
                break;
            }
            sb.append(escape(line)).append('\n');
            used += line.length() + 1;
            shown++;
        }
        if (shown == 0) {
            return "";
        }
        int rest = lines.length - i;
        if (rest > 0) {
            sb.append("  … ещё ").append(rest).append(" стр.\n");
        }
        return "<pre>" + sb.toString().stripTrailing() + "</pre>\n";
    }

    private static boolean isFrame(String line) {
        String trimmed = line.stripLeading();
        return trimmed.startsWith("at ") || trimmed.startsWith("Caused by:") || trimmed.startsWith("...");
    }

    private static String icon(ErrorEvent event) {
        return switch (event.level()) {
            case "ERROR" -> "🔴";
            case "WARN" -> "🟡";
            default -> "⚪️";
        };
    }

    /** {@code com.example.order.OrderService} → {@code c.e.o.OrderService}. */
    static String abbreviate(String loggerName) {
        if (loggerName == null) {
            return "";
        }
        String[] parts = loggerName.split("\\.");
        if (parts.length <= 1) {
            return loggerName;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            if (!parts[i].isEmpty()) {
                sb.append(parts[i].charAt(0)).append('.');
            }
        }
        return sb.append(parts[parts.length - 1]).toString();
    }

    private static String simpleName(String className) {
        int dot = className.lastIndexOf('.');
        return dot < 0 ? className : className.substring(dot + 1);
    }

    private static String mdc(Map<String, String> mdc) {
        return mdc.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(", "));
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    /** 1 раз, 2 раза, 5 раз, 22 раза. */
    static String times(int n) {
        int mod100 = n % 100;
        int mod10 = n % 10;
        return mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14) ? "раза" : "раз";
    }
}
