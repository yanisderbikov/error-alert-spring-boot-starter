package com.github.yanisderbikov.erroralert.telegram;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Минимальный клиент Bot API на JDK HttpClient: без лишних зависимостей в сервисе. */
public class TelegramClient {

    private static final Pattern RETRY_AFTER = Pattern.compile("\"retry_after\"\\s*:\\s*(\\d+)");
    private static final long MAX_RETRY_AFTER_SECONDS = 30;

    private final HttpClient http;
    private final URI sendMessageUri;
    private final Duration timeout;

    public TelegramClient(String apiUrl, String botToken, Duration timeout) {
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).build();
        String base = apiUrl.endsWith("/") ? apiUrl.substring(0, apiUrl.length() - 1) : apiUrl;
        this.sendMessageUri = URI.create(base + "/bot" + botToken.trim() + "/sendMessage");
    }

    /**
     * Отправляет сообщение. На 429 один раз ждёт retry_after (не дольше 30 с) и повторяет;
     * если Telegram не разобрал HTML, повторяет простым текстом.
     */
    public void sendMessage(String chatId, Integer messageThreadId, String html, boolean disableNotification)
            throws IOException, InterruptedException {
        boolean asHtml = true;
        boolean retriedRateLimit = false;
        while (true) {
            HttpResponse<String> response = post(chatId, messageThreadId,
                    asHtml ? html : plain(html), asHtml, disableNotification);
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return;
            }
            String body = response.body();
            if (status == 429 && !retriedRateLimit) {
                retriedRateLimit = true;
                Thread.sleep(Duration.ofSeconds(retryAfterSeconds(body)).toMillis());
                continue;
            }
            if (status == 400 && asHtml && body != null && body.contains("can't parse entities")) {
                asHtml = false;
                continue;
            }
            throw new TelegramApiException(status, body);
        }
    }

    private HttpResponse<String> post(String chatId, Integer threadId, String text, boolean html,
                                      boolean disableNotification) throws IOException, InterruptedException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("chat_id", chatId);
        form.put("text", text);
        if (html) {
            form.put("parse_mode", "HTML");
        }
        form.put("disable_web_page_preview", "true");
        if (threadId != null) {
            form.put("message_thread_id", threadId.toString());
        }
        if (disableNotification) {
            form.put("disable_notification", "true");
        }
        String body = form.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(sendMessageUri)
                .timeout(timeout)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String plain(String html) {
        String text = TelegramHtml.toPlainText(html);
        return text.length() <= TelegramHtml.MAX_MESSAGE_LENGTH ? text : text.substring(0, TelegramHtml.MAX_MESSAGE_LENGTH);
    }

    static long retryAfterSeconds(String body) {
        if (body != null) {
            Matcher m = RETRY_AFTER.matcher(body);
            if (m.find()) {
                return Math.min(MAX_RETRY_AFTER_SECONDS, Math.max(1, Long.parseLong(m.group(1))));
            }
        }
        return 5;
    }
}
