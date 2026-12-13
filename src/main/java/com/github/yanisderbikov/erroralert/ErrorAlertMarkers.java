package com.github.yanisderbikov.erroralert;

import org.slf4j.Marker;
import org.slf4j.MarkerFactory;

/** SLF4J-маркеры стартера. */
public final class ErrorAlertMarkers {

    /**
     * Ошибка попадёт в лог, но уведомления не будет:
     * {@code log.error(ErrorAlertMarkers.NO_ALERT, "Клиент прислал мусор: {}", body)}.
     */
    public static final Marker NO_ALERT = MarkerFactory.getMarker("NO_ALERT");

    private ErrorAlertMarkers() {
    }
}
