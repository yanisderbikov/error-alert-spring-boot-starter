package com.github.yanisderbikov.erroralert.telegram;

import com.github.yanisderbikov.erroralert.ErrorAlertHandler;
import com.github.yanisderbikov.erroralert.ErrorAlertProperties;
import com.github.yanisderbikov.erroralert.ErrorEvent;

import java.time.ZoneId;
import java.util.List;

/** Обработчик по умолчанию: отправляет уведомление во все чаты из {@code error-alert.telegram.chat-id}. */
public class TelegramErrorAlertHandler implements ErrorAlertHandler {

    private final TelegramClient client;
    private final TelegramMessageFormatter formatter;
    private final List<String> chatIds;
    private final Integer messageThreadId;
    private final boolean disableNotification;

    public TelegramErrorAlertHandler(TelegramClient client, TelegramMessageFormatter formatter,
                                     ErrorAlertProperties.Telegram properties) {
        this.client = client;
        this.formatter = formatter;
        this.chatIds = properties.chatIdList();
        this.messageThreadId = properties.getMessageThreadId();
        this.disableNotification = properties.isDisableNotification();
    }

    public static TelegramClient client(ErrorAlertProperties.Telegram properties) {
        return new TelegramClient(properties.getApiUrl(), properties.getBotToken(), properties.getTimeout());
    }

    public static TelegramMessageFormatter defaultFormatter(ErrorAlertProperties.Telegram properties) {
        return new DefaultTelegramMessageFormatter(properties.getMaxStackTraceLines(), ZoneId.of(properties.getTimeZone()));
    }

    @Override
    public void handle(ErrorEvent event) throws Exception {
        String text = formatter.format(event);
        Exception failure = null;
        for (String chatId : chatIds) {
            try {
                client.sendMessage(chatId, messageThreadId, text, disableNotification);
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                // Остальные чаты всё равно получают уведомление
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
