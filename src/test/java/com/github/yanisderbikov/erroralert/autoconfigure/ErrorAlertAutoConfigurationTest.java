package com.github.yanisderbikov.erroralert.autoconfigure;

import com.github.yanisderbikov.erroralert.ErrorAlertHandler;
import com.github.yanisderbikov.erroralert.ErrorAlertMarkers;
import com.github.yanisderbikov.erroralert.ErrorEvent;
import com.github.yanisderbikov.erroralert.ErrorEventFilter;
import com.github.yanisderbikov.erroralert.TelegramStub;
import com.github.yanisderbikov.erroralert.core.ErrorAlertDispatcher;
import com.github.yanisderbikov.erroralert.logback.ErrorAlertLogbackInstaller;
import com.github.yanisderbikov.erroralert.telegram.TelegramErrorAlertHandler;
import com.github.yanisderbikov.erroralert.telegram.TelegramMessageFormatter;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorAlertAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ErrorAlertAutoConfiguration.class))
            .withPropertyValues("spring.application.name=orders");

    private static final Logger appLog = LoggerFactory.getLogger("com.example.order.OrderService");

    @Test
    void withoutTelegramSettingsNothingIsMonitored() {
        runner.run(context -> {
            assertThat(context).doesNotHaveBean(TelegramErrorAlertHandler.class);
            assertThat(context.getBean(ErrorAlertLogbackInstaller.class).isInstalled()).isFalse();
        });
    }

    @Test
    void blankEnvironmentVariablesDoNotEnableTelegram() {
        runner.withPropertyValues("error-alert.telegram.bot-token=", "error-alert.telegram.chat-id=1")
                .run(context -> assertThat(context).doesNotHaveBean(TelegramErrorAlertHandler.class));
    }

    @Test
    void disabledStarterCreatesNoBeans() {
        runner.withPropertyValues("error-alert.enabled=false", "error-alert.telegram.bot-token=t",
                        "error-alert.telegram.chat-id=1")
                .run(context -> assertThat(context).doesNotHaveBean(ErrorAlertDispatcher.class)
                        .doesNotHaveBean(ErrorAlertLogbackInstaller.class));
    }

    @Test
    void customFormatterReplacesDefault() {
        runner.withPropertyValues("error-alert.telegram.bot-token=t", "error-alert.telegram.chat-id=1")
                .withBean(TelegramMessageFormatter.class, () -> e -> "custom")
                .run(context -> assertThat(context).hasSingleBean(TelegramMessageFormatter.class)
                        .hasSingleBean(TelegramErrorAlertHandler.class));
    }

    @Test
    void errorLogGoesToTelegram() throws Exception {
        try (TelegramStub stub = new TelegramStub()) {
            runner.withPropertyValues("error-alert.telegram.bot-token=123:abc", "error-alert.telegram.chat-id=-100,42",
                            "error-alert.telegram.api-url=" + stub.url(), "error-alert.environment=prod")
                    .run(context -> {
                        assertThat(context.getBean(ErrorAlertLogbackInstaller.class).isInstalled()).isTrue();

                        appLog.warn("just a warning");
                        appLog.error(ErrorAlertMarkers.NO_ALERT, "silenced");
                        MDC.put("requestId", "r-1");
                        try {
                            appLog.error("Order {} failed", 42, new IllegalStateException("payment declined"));
                        } finally {
                            MDC.clear();
                        }

                        Map<String, String> first = stub.next();
                        Map<String, String> second = stub.next();
                        assertThat(first.get("chat_id")).isEqualTo("-100");
                        assertThat(second.get("chat_id")).isEqualTo("42");
                        assertThat(first.get("text"))
                                .contains("<b>orders</b> · prod")
                                .contains("Order 42 failed")
                                .contains("<b>IllegalStateException</b>: payment declined")
                                .contains("requestId=r-1");
                        assertThat(stub.nextOrNull(1500)).as("warning and NO_ALERT are not sent").isNull();
                    });
        }
    }

    @Test
    void customHandlerAndFilterWorkWithoutTelegram() {
        BlockingQueue<ErrorEvent> received = new LinkedBlockingQueue<>();
        runner.withPropertyValues("error-alert.ignored-loggers=com.example.noisy",
                        "error-alert.ignored-exceptions=java.util.concurrent.TimeoutException")
                .withUserConfiguration(CustomHandlerConfig.class)
                .withBean(BlockingQueue.class, () -> received)
                .run(context -> {
                    LoggerFactory.getLogger("com.example.noisy.Client").error("ignored logger");
                    appLog.error("wrapped", new RuntimeException(new java.util.concurrent.TimeoutException()));
                    appLog.error("filtered out by bean");
                    appLog.error("delivered");

                    ErrorEvent event = received.poll(5, TimeUnit.SECONDS);
                    assertThat(event).isNotNull();
                    assertThat(event.message()).isEqualTo("delivered");
                    assertThat(event.application()).isEqualTo("orders");
                    assertThat(received.poll(1000, TimeUnit.MILLISECONDS)).isNull();
                });
    }

    @Test
    void handlerFailureDoesNotLoop() {
        BlockingQueue<ErrorEvent> received = new LinkedBlockingQueue<>();
        runner.withBean("failing", ErrorAlertHandler.class, () -> e -> {
                    received.add(e);
                    // Сбой обработчика пишется в лог из фонового потока и не должен вернуться в очередь
                    LoggerFactory.getLogger("com.example.Other").error("handler-side error");
                    throw new IllegalStateException("down");
                })
                .run(context -> {
                    appLog.error("once");
                    assertThat(received.poll(5, TimeUnit.SECONDS)).isNotNull();
                    assertThat(received.poll(1500, TimeUnit.MILLISECONDS)).isNull();
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomHandlerConfig {

        @Bean
        @SuppressWarnings("unchecked")
        ErrorAlertHandler queueHandler(BlockingQueue<?> queue) {
            return e -> ((BlockingQueue<ErrorEvent>) queue).add(e);
        }

        @Bean
        ErrorEventFilter skipFiltered() {
            return e -> !e.message().contains("filtered");
        }
    }
}
