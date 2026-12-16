package com.example.support;

import com.example.support.ui.DriverManager;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestWatcher;
import org.openqa.selenium.WebDriver;
import org.opentest4j.TestAbortedException;

/**
 * Global JUnit 5 extension (auto-detected via ServiceLoader) that ensures a PNG screenshot
 * or diagnostic failure card is saved for every failing test or lifecycle hook.
 */
public final class FailureScreenshotExtension
        implements TestWatcher, LifecycleMethodExecutionExceptionHandler {

    @Override
    public void testFailed(ExtensionContext context, Throwable cause) {
        capture("TEST", context, cause);
    }

    @Override
    public void handleBeforeAllMethodExecutionException(ExtensionContext context, Throwable throwable)
            throws Throwable {
        capture("BeforeAll", context, throwable);
        throw throwable;
    }

    @Override
    public void handleBeforeEachMethodExecutionException(ExtensionContext context, Throwable throwable)
            throws Throwable {
        capture("BeforeEach", context, throwable);
        throw throwable;
    }

    @Override
    public void handleAfterEachMethodExecutionException(ExtensionContext context, Throwable throwable)
            throws Throwable {
        capture("AfterEach", context, throwable);
        throw throwable;
    }

    @Override
    public void handleAfterAllMethodExecutionException(ExtensionContext context, Throwable throwable)
            throws Throwable {
        capture("AfterAll", context, throwable);
        throw throwable;
    }

    private static void capture(String phase, ExtensionContext context, Throwable cause) {
        if (cause instanceof TestAbortedException) {
            return;
        }
        try {
            DriverManager drivers = DriverManager.instance();
            WebDriver activeDriver = drivers.hasDriver() ? drivers.get() : null;
            FailureScreenshots.captureForJunit(context, phase, cause, activeDriver);
        } catch (Throwable ignored) {
            // Never mask the original test failure.
        }
    }
}
