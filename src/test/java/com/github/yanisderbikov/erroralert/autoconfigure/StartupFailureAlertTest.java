package com.github.yanisderbikov.erroralert.autoconfigure;

import com.github.yanisderbikov.erroralert.TelegramStub;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StartupFailureAlertTest {

    @Test
    void failedStartupIsReported() throws Exception {
        try (TelegramStub stub = new TelegramStub()) {
            SpringApplication app = new SpringApplication(BrokenApp.class);
            app.setWebApplicationType(WebApplicationType.NONE);

            assertThatThrownBy(() -> app.run("--spring.application.name=billing",
                    "--error-alert.telegram.bot-token=t", "--error-alert.telegram.chat-id=1",
                    "--error-alert.telegram.api-url=" + stub.url(), "--spring.main.banner-mode=off"))
                    .hasRootCauseMessage("database is unreachable");

            Map<String, String> form = stub.next();
            assertThat(form).isNotNull();
            assertThat(form.get("text")).contains("<b>billing</b>").contains("Приложение не запустилось")
                    .contains("database is unreachable");
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(ErrorAlertAutoConfiguration.class)
    static class BrokenApp {

        @Bean
        InitializingBean brokenBean() {
            return () -> {
                throw new IllegalStateException("database is unreachable");
            };
        }
    }
}
