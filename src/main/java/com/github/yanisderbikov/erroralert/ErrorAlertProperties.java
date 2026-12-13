package com.github.yanisderbikov.erroralert;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Настройки стартера, префикс {@code error-alert}. */
@ConfigurationProperties(prefix = "error-alert")
public class ErrorAlertProperties {

    /** Включает перехват ошибок из лога. */
    private boolean enabled = true;

    /** Имя приложения в уведомлении. По умолчанию spring.application.name. */
    private String applicationName;

    /** Окружение в уведомлении (prod, dev...). По умолчанию активные Spring-профили. */
    private String environment;

    /** С какого уровня лога слать уведомления: ERROR или WARN. */
    private String minLevel = "ERROR";

    /**
     * Окно склейки одинаковых ошибок: первая уходит сразу, повторы за окно приходят одной сводкой
     * «повторилось ещё N раз». 0 отключает склейку.
     */
    private Duration dedupWindow = Duration.ofMinutes(10);

    /** Сколько уведомлений максимум за минуту; лишние считаются и приходят одной строкой. 0 — без лимита. */
    private int maxAlertsPerMinute = 20;

    /** Размер очереди между логгером и фоновым потоком; при переполнении события отбрасываются и считаются. */
    private int queueCapacity = 1000;

    /** Сколько ждать отправки оставшихся уведомлений при остановке приложения. */
    private Duration shutdownTimeout = Duration.ofSeconds(10);

    /** Префиксы логгеров, ошибки которых не нужны, например org.apache.catalina.connector. */
    private List<String> ignoredLoggers = new ArrayList<>();

    /**
     * Полные имена классов исключений, при которых уведомления не будет. Проверяется вся цепочка причин,
     * сравнение по точному имени класса.
     */
    private List<String> ignoredExceptions = new ArrayList<>();

    /** Отправить уведомление, если приложение упало при старте (контекст не поднялся). */
    private boolean notifyStartupFailure = true;

    private final Telegram telegram = new Telegram();

    public static class Telegram {

        /** Включает отправку в Telegram, если заданы bot-token и chat-id. */
        private boolean enabled = true;

        /** Токен бота от @BotFather. */
        private String botToken;

        /** Id чата или канала; несколько — через запятую. */
        private String chatId;

        /** Id темы в чате с темами (forum), если писать нужно в конкретную тему. */
        private Integer messageThreadId;

        /** Адрес Bot API; менять нужно только для своего сервера Bot API или в тестах. */
        private String apiUrl = "https://api.telegram.org";

        /** Сколько строк стектрейса показывать. */
        private int maxStackTraceLines = 25;

        /** Часовой пояс времени в уведомлении. */
        private String timeZone = "UTC";

        /** Таймаут подключения и ответа Telegram. */
        private Duration timeout = Duration.ofSeconds(10);

        /** Присылать уведомления без звука. */
        private boolean disableNotification = false;

        public boolean isConfigured() {
            return enabled && botToken != null && !botToken.isBlank() && !chatIdList().isEmpty();
        }

        public List<String> chatIdList() {
            if (chatId == null || chatId.isBlank()) {
                return List.of();
            }
            return Arrays.stream(chatId.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getBotToken() {
            return botToken;
        }

        public void setBotToken(String botToken) {
            this.botToken = botToken;
        }

        public String getChatId() {
            return chatId;
        }

        public void setChatId(String chatId) {
            this.chatId = chatId;
        }

        public Integer getMessageThreadId() {
            return messageThreadId;
        }

        public void setMessageThreadId(Integer messageThreadId) {
            this.messageThreadId = messageThreadId;
        }

        public String getApiUrl() {
            return apiUrl;
        }

        public void setApiUrl(String apiUrl) {
            this.apiUrl = apiUrl;
        }

        public int getMaxStackTraceLines() {
            return maxStackTraceLines;
        }

        public void setMaxStackTraceLines(int maxStackTraceLines) {
            this.maxStackTraceLines = maxStackTraceLines;
        }

        public String getTimeZone() {
            return timeZone;
        }

        public void setTimeZone(String timeZone) {
            this.timeZone = timeZone;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }

        public boolean isDisableNotification() {
            return disableNotification;
        }

        public void setDisableNotification(boolean disableNotification) {
            this.disableNotification = disableNotification;
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getApplicationName() {
        return applicationName;
    }

    public void setApplicationName(String applicationName) {
        this.applicationName = applicationName;
    }

    public String getEnvironment() {
        return environment;
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    public String getMinLevel() {
        return minLevel;
    }

    public void setMinLevel(String minLevel) {
        this.minLevel = minLevel;
    }

    public Duration getDedupWindow() {
        return dedupWindow;
    }

    public void setDedupWindow(Duration dedupWindow) {
        this.dedupWindow = dedupWindow;
    }

    public int getMaxAlertsPerMinute() {
        return maxAlertsPerMinute;
    }

    public void setMaxAlertsPerMinute(int maxAlertsPerMinute) {
        this.maxAlertsPerMinute = maxAlertsPerMinute;
    }

    public int getQueueCapacity() {
        return queueCapacity;
    }

    public void setQueueCapacity(int queueCapacity) {
        this.queueCapacity = queueCapacity;
    }

    public Duration getShutdownTimeout() {
        return shutdownTimeout;
    }

    public void setShutdownTimeout(Duration shutdownTimeout) {
        this.shutdownTimeout = shutdownTimeout;
    }

    public List<String> getIgnoredLoggers() {
        return ignoredLoggers;
    }

    public void setIgnoredLoggers(List<String> ignoredLoggers) {
        this.ignoredLoggers = ignoredLoggers;
    }

    public List<String> getIgnoredExceptions() {
        return ignoredExceptions;
    }

    public void setIgnoredExceptions(List<String> ignoredExceptions) {
        this.ignoredExceptions = ignoredExceptions;
    }

    public boolean isNotifyStartupFailure() {
        return notifyStartupFailure;
    }

    public void setNotifyStartupFailure(boolean notifyStartupFailure) {
        this.notifyStartupFailure = notifyStartupFailure;
    }

    public Telegram getTelegram() {
        return telegram;
    }
}
