package com.github.yanisderbikov.erroralert.telegram;

import java.util.regex.Pattern;

/** Помощники для HTML-разметки Telegram. */
public final class TelegramHtml {

    /** Лимит Telegram на длину сообщения после разбора разметки. */
    public static final int MAX_MESSAGE_LENGTH = 4096;

    private static final Pattern TAG = Pattern.compile("<[^>]+>");

    private TelegramHtml() {
    }

    public static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Текст без тегов и сущностей — то, что увидит пользователь. */
    public static String toPlainText(String html) {
        return TAG.matcher(html).replaceAll("")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&");
    }

    /** Длина, которую считает Telegram. */
    public static int visibleLength(String html) {
        return toPlainText(html).length();
    }
}
