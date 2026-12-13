package com.github.yanisderbikov.erroralert.telegram;

import com.github.yanisderbikov.erroralert.TelegramStub;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelegramClientTest {

    @Test
    void sendsHtmlMessage() throws Exception {
        try (TelegramStub stub = new TelegramStub()) {
            new TelegramClient(stub.url() + "/", "123:abc", Duration.ofSeconds(5))
                    .sendMessage("-100500", 7, "<b>hi</b>", true);

            Map<String, String> form = stub.next();
            assertThat(stub.nextPath()).isEqualTo("/bot123:abc/sendMessage");
            assertThat(form).containsEntry("chat_id", "-100500").containsEntry("text", "<b>hi</b>")
                    .containsEntry("parse_mode", "HTML").containsEntry("message_thread_id", "7")
                    .containsEntry("disable_notification", "true");
        }
    }

    @Test
    void fallsBackToPlainTextWhenHtmlIsRejected() throws Exception {
        try (TelegramStub stub = new TelegramStub()) {
            AtomicInteger calls = new AtomicInteger();
            stub.respondWith(() -> calls.incrementAndGet() == 1 ? 400 : 200,
                    "{\"ok\":false,\"description\":\"Bad Request: can't parse entities\"}");

            new TelegramClient(stub.url(), "t", Duration.ofSeconds(5)).sendMessage("1", null, "<b>a &amp; b</b>", false);

            stub.next();
            Map<String, String> retry = stub.next();
            assertThat(retry).containsEntry("text", "a & b").doesNotContainKey("parse_mode");
        }
    }

    @Test
    void throwsWithoutLeakingToken() throws Exception {
        try (TelegramStub stub = new TelegramStub()) {
            stub.respondWith(() -> 403, "{\"ok\":false,\"description\":\"Forbidden: bot was kicked\"}");

            assertThatThrownBy(() -> new TelegramClient(stub.url(), "secret-token", Duration.ofSeconds(5))
                    .sendMessage("1", null, "x", false))
                    .isInstanceOf(TelegramApiException.class)
                    .hasMessageContaining("403").hasMessageContaining("bot was kicked")
                    .hasMessageNotContaining("secret-token");
        }
    }

    @Test
    void parsesRetryAfter() {
        assertThat(TelegramClient.retryAfterSeconds("{\"parameters\":{\"retry_after\": 3}}")).isEqualTo(3);
        assertThat(TelegramClient.retryAfterSeconds("{\"parameters\":{\"retry_after\":300}}")).isEqualTo(30);
        assertThat(TelegramClient.retryAfterSeconds("{}")).isEqualTo(5);
    }
}
