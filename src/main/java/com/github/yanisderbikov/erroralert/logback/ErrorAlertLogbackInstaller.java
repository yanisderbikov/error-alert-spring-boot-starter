package com.github.yanisderbikov.erroralert.logback;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import com.github.yanisderbikov.erroralert.core.ErrorAlertDispatcher;
import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;

/**
 * Вешает {@link ErrorAlertAppender} на корневой логгер при создании бина и снимает при остановке
 * контекста, досылая оставшиеся уведомления. Logback-конфиг приложения не трогает.
 */
public class ErrorAlertLogbackInstaller implements InitializingBean, DisposableBean {

    private static final org.slf4j.Logger log = LoggerFactory.getLogger(ErrorAlertLogbackInstaller.class);

    private final ErrorAlertDispatcher dispatcher;
    private final ErrorAlertAppender appender;
    private Logger rootLogger;

    public ErrorAlertLogbackInstaller(ErrorAlertDispatcher dispatcher, ErrorAlertAppender appender) {
        this.dispatcher = dispatcher;
        this.appender = appender;
    }

    @Override
    public void afterPropertiesSet() {
        if (!dispatcher.hasHandlers()) {
            log.info("Error alerts: no handlers configured (set error-alert.telegram.bot-token and chat-id "
                    + "or declare an ErrorAlertHandler bean), log is not monitored");
            return;
        }
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        if (!(factory instanceof LoggerContext context)) {
            log.warn("Error alerts: logging backend is {}, not Logback; log is not monitored",
                    factory.getClass().getName());
            return;
        }
        dispatcher.start();
        appender.setContext(context);
        appender.start();
        rootLogger = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        rootLogger.addAppender(appender);
        log.info("Error alerts: monitoring log, handlers: {}", dispatcher.getHandlers().stream()
                .map(h -> h.getClass().getSimpleName()).toList());
    }

    @Override
    public void destroy() {
        if (rootLogger != null) {
            rootLogger.detachAppender(appender);
            appender.stop();
            rootLogger = null;
        }
        dispatcher.close();
    }

    public boolean isInstalled() {
        return rootLogger != null;
    }
}
