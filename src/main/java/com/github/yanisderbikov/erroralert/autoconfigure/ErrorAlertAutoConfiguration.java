package com.github.yanisderbikov.erroralert.autoconfigure;

import ch.qos.logback.classic.Level;
import com.github.yanisderbikov.erroralert.ErrorAlertHandler;
import com.github.yanisderbikov.erroralert.ErrorAlertProperties;
import com.github.yanisderbikov.erroralert.ErrorEventFilter;
import com.github.yanisderbikov.erroralert.core.ErrorAlertDispatcher;
import com.github.yanisderbikov.erroralert.core.ErrorEventFactory;
import com.github.yanisderbikov.erroralert.logback.ErrorAlertAppender;
import com.github.yanisderbikov.erroralert.logback.ErrorAlertLogbackInstaller;
import com.github.yanisderbikov.erroralert.telegram.TelegramClient;
import com.github.yanisderbikov.erroralert.telegram.TelegramErrorAlertHandler;
import com.github.yanisderbikov.erroralert.telegram.TelegramMessageFormatter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.time.Clock;
import java.util.Locale;

/**
 * Подключается сама, как только стартер есть в зависимостях. Без настроек Telegram и без своих
 * {@link ErrorAlertHandler} ничего не делает.
 */
@AutoConfiguration
@ConditionalOnClass(name = "ch.qos.logback.classic.LoggerContext")
@ConditionalOnProperty(prefix = "error-alert", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(ErrorAlertProperties.class)
public class ErrorAlertAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ErrorEventFactory errorAlertEventFactory(ErrorAlertProperties properties, Environment environment) {
        return eventFactory(properties, environment, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnMissingBean
    public ErrorAlertDispatcher errorAlertDispatcher(ErrorAlertProperties properties, ErrorEventFactory eventFactory,
                                                     ObjectProvider<ErrorAlertHandler> handlers,
                                                     ObjectProvider<ErrorEventFilter> filters) {
        return new ErrorAlertDispatcher(handlers.orderedStream().toList(), filters.orderedStream().toList(),
                eventFactory, properties.getDedupWindow(), properties.getMaxAlertsPerMinute(),
                properties.getQueueCapacity(), properties.getShutdownTimeout(), Clock.systemUTC());
    }

    @Bean
    public ErrorAlertLogbackInstaller errorAlertLogbackInstaller(ErrorAlertDispatcher dispatcher,
                                                                 ErrorEventFactory eventFactory,
                                                                 ErrorAlertProperties properties) {
        Level minLevel = Level.toLevel(properties.getMinLevel().toUpperCase(Locale.ROOT), Level.ERROR);
        ErrorAlertAppender appender = new ErrorAlertAppender(dispatcher, eventFactory, minLevel,
                properties.getIgnoredLoggers(), properties.getIgnoredExceptions());
        return new ErrorAlertLogbackInstaller(dispatcher, appender);
    }

    @Configuration(proxyBeanMethods = false)
    @Conditional(OnTelegramConfiguredCondition.class)
    static class TelegramConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public TelegramMessageFormatter errorAlertTelegramMessageFormatter(ErrorAlertProperties properties) {
            return TelegramErrorAlertHandler.defaultFormatter(properties.getTelegram());
        }

        @Bean
        @ConditionalOnMissingBean
        public TelegramClient errorAlertTelegramClient(ErrorAlertProperties properties) {
            return TelegramErrorAlertHandler.client(properties.getTelegram());
        }

        @Bean
        @ConditionalOnMissingBean
        public TelegramErrorAlertHandler telegramErrorAlertHandler(TelegramClient client,
                                                                   TelegramMessageFormatter formatter,
                                                                   ErrorAlertProperties properties) {
            return new TelegramErrorAlertHandler(client, formatter, properties.getTelegram());
        }
    }

    static ErrorEventFactory eventFactory(ErrorAlertProperties properties, Environment environment, Clock clock) {
        String application = firstNonBlank(properties.getApplicationName(),
                environment.getProperty("spring.application.name"), "application");
        String env = properties.getEnvironment();
        if (env == null || env.isBlank()) {
            String[] profiles = environment.getActiveProfiles();
            env = profiles.length == 0 ? null : String.join(",", profiles);
        }
        return new ErrorEventFactory(application, env, ErrorEventFactory.resolveHost(), clock);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
