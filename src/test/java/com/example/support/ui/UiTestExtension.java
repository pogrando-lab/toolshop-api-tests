package com.example.support.ui;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestWatcher;

public final class UiTestExtension implements TestWatcher {
    private final DriverManager drivers = DriverManager.instance();

    @Override
    public void testFailed(ExtensionContext context, Throwable cause) {
        try {
            if (drivers.hasDriver()) {
                UiScreenshots.capture(context.getRequiredTestClass().getSimpleName()
                        + "-" + context.getRequiredTestMethod().getName(), drivers.get());
            }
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
