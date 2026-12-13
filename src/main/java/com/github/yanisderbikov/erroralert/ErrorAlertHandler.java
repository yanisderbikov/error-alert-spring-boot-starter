package com.github.yanisderbikov.erroralert;

/**
 * Что делать с ошибкой. Объяви бин этого типа — и он будет вызываться для каждой ошибки
 * (вместе с Telegram, если тот настроен). Порядок задаётся {@code @Order}.
 *
 * <p>Вызывается в отдельном фоновом потоке, по одному событию за раз, после фильтров, склейки повторов
 * и ограничения частоты. Исключение из обработчика не мешает остальным: оно пишется в лог как WARN
 * и уведомлений не порождает.
 */
@FunctionalInterface
public interface ErrorAlertHandler {

    void handle(ErrorEvent event) throws Exception;
}
