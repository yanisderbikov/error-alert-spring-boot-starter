package com.github.yanisderbikov.erroralert.telegram;

import com.github.yanisderbikov.erroralert.ErrorEvent;
import com.github.yanisderbikov.erroralert.core.ErrorEventFactory;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultTelegramMessageFormatterTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-13T10:15:42Z"), ZoneOffset.UTC);
    private final ErrorEventFactory factory = new ErrorEventFactory("offer-back", "prod", "web-1", clock);
    private final DefaultTelegramMessageFormatter formatter =
            new DefaultTelegramMessageFormatter(25, ZoneId.of("UTC"));

    @Test
    void formatsErrorWithExceptionAndEscapesHtml() {
        Exception cause = new java.net.SocketTimeoutException("Read timed out");
        ErrorEvent event = factory.fromThrowable("ERROR", "com.example.order.OrderService",
                "Заказ <42> & оплата", new IllegalStateException("payment declined", cause));

        String html = formatter.format(event);

        assertThat(html)
                .startsWith("🔴 <b>offer-back</b> · prod\n")
                .contains("<b>ERROR</b> <code>c.e.o.OrderService</code>")
                .contains("Заказ &lt;42&gt; &amp; оплата")
                .contains("<b>IllegalStateException</b>: payment declined")
                .contains("↳ <b>SocketTimeoutException</b>: Read timed out")
                .contains("<pre>  at com.github.yanisderbikov")
                .contains("🕒 2026-12-13 10:15:42 UTC · 🖥 web-1");
        assertThat(html).doesNotContain("<pre>java.lang.IllegalStateException");
    }

    @Test
    void repeatSummaryHasNoStackTrace() {
        ErrorEvent event = factory.fromThrowable("ERROR", "x.Y", "boom", new RuntimeException("boom"))
                .asRepeatSummary(22, Instant.parse("2026-12-13T10:05:00Z"));

        String html = formatter.format(event);

        assertThat(html).contains("🔁 <b>Повторилось ещё 22 раза</b> с 10:05:00 UTC").doesNotContain("<pre>");
    }

    @Test
    void neverExceedsTelegramLimit() {
        RuntimeException deep = new RuntimeException("x".repeat(5000));
        for (int i = 0; i < 30; i++) {
            deep = new RuntimeException("level " + i + " " + "<&>".repeat(200), deep);
        }
        ErrorEvent event = factory.fromThrowable("ERROR", "x.Y", "m".repeat(10_000), deep);

        String html = new DefaultTelegramMessageFormatter(10_000, ZoneId.of("UTC")).format(event);

        assertThat(TelegramHtml.visibleLength(html)).isLessThanOrEqualTo(TelegramHtml.MAX_MESSAGE_LENGTH);
        assertThat(html).contains("<pre>").contains("</pre>");
    }

    @Test
    void pluralisesTimes() {
        assertThat(DefaultTelegramMessageFormatter.times(1)).isEqualTo("раз");
        assertThat(DefaultTelegramMessageFormatter.times(3)).isEqualTo("раза");
        assertThat(DefaultTelegramMessageFormatter.times(12)).isEqualTo("раз");
        assertThat(DefaultTelegramMessageFormatter.times(57)).isEqualTo("раз");
    }
}
