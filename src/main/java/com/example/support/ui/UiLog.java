package com.example.support.ui;

import java.util.logging.Logger;

public final class UiLog {
    private static final Logger LOGGER = Logger.getLogger("ui-tests");

    private UiLog() {
    }

    public static void info(String message) {
        LOGGER.info(message);
    }

    public static void warn(String message) {
        LOGGER.warning(message);
    }
}
