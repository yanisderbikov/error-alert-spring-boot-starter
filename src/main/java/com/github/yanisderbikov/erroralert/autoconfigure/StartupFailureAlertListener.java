package com.github.yanisderbikov.erroralert.autoconfigure;

import com.github.yanisderbikov.erroralert.ErrorAlertProperties;
import com.github.yanisderbikov.erroralert.ErrorEvent;
import com.github.yanisderbikov.erroralert.telegram.TelegramErrorAlertHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationFailedEvent;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;

import java.time.Clock;

/**
 * Уведомление о том, что приложение не поднялось. Когда контекст падает при старте, бины стартера
 * уже уничтожены, поэтому слушатель регистрируется через spring.factories и шлёт в Telegram сам, синхронно.
 * Если контекст успел подняться (упал ApplicationRunner), ошибку «Application run failed» поймает
 * обычный appender, и здесь ничего не делается.
 */
public class StartupFailureAlertListener implements ApplicationListener<ApplicationFailedEvent> {

    private static final Logger log = LoggerFactory.getLogger(StartupFailureAlertListener.class);

    @Override
    public void onApplicationEvent(ApplicationFailedEvent event) {
        ConfigurableApplicationContext context = event.getApplicationContext();
        if (context == null || context.isActive()) {
            return;
        }
        try {
            ErrorAlertProperties properties = Binder.get(context.getEnvironment())
                    .bind("error-alert", ErrorAlertProperties.class)
                    .orElseGet(ErrorAlertProperties::new);
            if (!properties.isEnabled() || !properties.isNotifyStartupFailure()
                    || !properties.getTelegram().isConfigured()) {
                return;
            }
            Class<?> mainClass = event.getSpringApplication().getMainApplicationClass();
            ErrorEvent alert = ErrorAlertAutoConfiguration
                    .eventFactory(properties, context.getEnvironment(), Clock.systemUTC())
                    .fromThrowable("ERROR", mainClass != null ? mainClass.getName() : "SpringApplication",
                            "Приложение не запустилось", event.getException());
            ErrorAlertProperties.Telegram telegram = properties.getTelegram();
            new TelegramErrorAlertHandler(TelegramErrorAlertHandler.client(telegram),
                    TelegramErrorAlertHandler.defaultFormatter(telegram), telegram).handle(alert);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Error alerts: could not send startup failure alert: {}", e.toString());
        }
    }
}
