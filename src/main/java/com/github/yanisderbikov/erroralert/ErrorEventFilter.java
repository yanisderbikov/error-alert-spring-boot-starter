package com.github.yanisderbikov.erroralert;

/**
 * Отсеивает ошибки, о которых не нужно уведомлять. Объяви бин этого типа; если хотя бы один
 * фильтр вернул {@code false}, событие пропускается. Вызывается в фоновом потоке до склейки повторов.
 */
@FunctionalInterface
public interface ErrorEventFilter {

    boolean shouldAlert(ErrorEvent event);
}
