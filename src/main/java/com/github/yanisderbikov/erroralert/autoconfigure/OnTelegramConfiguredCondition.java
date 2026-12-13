package com.github.yanisderbikov.erroralert.autoconfigure;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Telegram включается, только если токен и чат заданы и не пустые: {@code @ConditionalOnProperty}
 * сработал бы и на {@code bot-token: ${TOKEN:}} с пустой переменной окружения.
 */
class OnTelegramConfiguredCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Environment env = context.getEnvironment();
        if (!env.getProperty("error-alert.telegram.enabled", Boolean.class, true)) {
            return ConditionOutcome.noMatch("error-alert.telegram.enabled=false");
        }
        if (isBlank(env.getProperty("error-alert.telegram.bot-token"))) {
            return ConditionOutcome.noMatch("error-alert.telegram.bot-token is not set");
        }
        if (isBlank(env.getProperty("error-alert.telegram.chat-id"))) {
            return ConditionOutcome.noMatch("error-alert.telegram.chat-id is not set");
        }
        return ConditionOutcome.match("error-alert.telegram.bot-token and chat-id are set");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
