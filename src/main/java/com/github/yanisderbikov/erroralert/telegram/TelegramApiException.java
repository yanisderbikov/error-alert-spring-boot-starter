package com.github.yanisderbikov.erroralert.telegram;

import java.io.IOException;

/** Telegram ответил ошибкой. Сообщение не содержит токена бота. */
public class TelegramApiException extends IOException {

    private final int statusCode;

    public TelegramApiException(int statusCode, String responseBody) {
        super("Telegram API responded " + statusCode + ": " + responseBody);
        this.statusCode = statusCode;
    }

    public int getStatusCode() {
        return statusCode;
    }
}
