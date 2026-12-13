package com.github.yanisderbikov.erroralert.telegram;

import com.github.yanisderbikov.erroralert.ErrorEvent;

/**
 * Текст уведомления в Telegram, в разметке HTML (parse_mode=HTML). Чтобы поменять вид сообщения,
 * объяви свой бин этого типа — он заменит {@link DefaultTelegramMessageFormatter}.
 * Не больше 4096 видимых символов; экранировать текст — {@link TelegramHtml#escape(String)}.
 */
@FunctionalInterface
public interface TelegramMessageFormatter {

    String format(ErrorEvent event);
}
