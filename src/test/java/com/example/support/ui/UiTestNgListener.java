package com.example.support.ui;

import org.testng.ITestListener;
import org.testng.ITestResult;
/** Captures a screenshot before closing a failed TestNG browser session. */
public final class UiTestNgListener implements ITestListener {
    private final DriverManager drivers = DriverManager.instance();

    @Override
    public void onTestFailure(ITestResult result) {
        try {
            if (!drivers.hasDriver()) return;
            UiScreenshots.capture(result.getTestClass().getName()
                    + "-" + result.getMethod().getMethodName(), drivers.get());
        } catch (Exception error) {
            UiLog.warn("TestNG screenshot capture failed: " + error.getClass().getSimpleName());
        } finally {
            drivers.close();
        }
    }

    @Override
    public void onTestSuccess(ITestResult result) {
        drivers.close();
    }

    @Override
    public void onTestSkipped(ITestResult result) {
        drivers.close();
    }
}
