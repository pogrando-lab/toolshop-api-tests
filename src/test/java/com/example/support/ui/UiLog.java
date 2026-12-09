package com.example.support.ui;

import java.util.logging.Level;
import java.util.logging.Logger;

/** Small structured step logger for UI scenarios. */
public final class UiLog {
    private static final Logger LOGGER = Logger.getLogger("ui-tests");

    private UiLog() { }

    public static void trace(String message) { LOGGER.finest(message); }
    public static void debug(String message) { LOGGER.fine(message); }
    public static void info(String message) { LOGGER.info(message); }
    public static void warn(String message) { LOGGER.warning(message); }
    public static void error(String message) { LOGGER.severe(message); }
    public static void fatal(String message) { LOGGER.log(Level.SEVERE, "FATAL: {0}", message); }
}
