package com.example.support.ui;

import com.example.support.FailureScreenshots;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestWatcher;
import org.openqa.selenium.WebDriver;

public final class UiTestExtension implements TestWatcher {
    private final DriverManager drivers = DriverManager.instance();

    @Override
    public void testFailed(ExtensionContext context, Throwable cause) {
        try {
            WebDriver driver = drivers.hasDriver() ? drivers.get() : null;
            FailureScreenshots.captureForJunit(context, "TEST", cause, driver);
        } catch (Exception error) {
            UiLog.warn("Screenshot capture failed: " + error.getClass().getSimpleName());
        } finally {
            drivers.close();
        }
    }

    @Override
    public void testSuccessful(ExtensionContext context) {
        drivers.close();
    }

    @Override
    public void testAborted(ExtensionContext context, Throwable cause) {
        drivers.close();
    }
}
