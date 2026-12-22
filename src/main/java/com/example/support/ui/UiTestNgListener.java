package com.example.support.ui;

import com.example.support.FailureScreenshots;
import org.openqa.selenium.WebDriver;
import org.testng.IConfigurationListener;
import org.testng.ITestListener;
import org.testng.ITestResult;
import org.testng.SkipException;

/** Captures a browser screenshot for TestNG failures before closing the session. */
public final class UiTestNgListener implements ITestListener, IConfigurationListener {
    private static final String CAPTURED_ATTR = "failureScreenshotCaptured";
    private final DriverManager drivers = DriverManager.instance();

    @Override
    public void onTestFailure(ITestResult result) {
        captureAndClose(result);
    }

    @Override
    public void onConfigurationFailure(ITestResult result) {
        captureAndClose(result);
    }

    @Override
    public void onConfigurationSkip(ITestResult result) {
        drivers.close();
    }

    @Override
    public void onTestSuccess(ITestResult result) {
        drivers.close();
    }

    @Override
    public void onTestSkipped(ITestResult result) {
        drivers.close();
    }

    private void captureAndClose(ITestResult result) {
        try {
            if (!(result.getThrowable() instanceof SkipException)) {
                boolean alreadyCaptured;
                synchronized (result) {
                    alreadyCaptured = Boolean.TRUE.equals(result.getAttribute(CAPTURED_ATTR));
                    if (!alreadyCaptured) {
                        result.setAttribute(CAPTURED_ATTR, Boolean.TRUE);
                    }
                }
                if (!alreadyCaptured) {
                    String fqClass = result.getTestClass() != null ? result.getTestClass().getName() : "UnknownClass";
                    String simpleClass = fqClass.contains(".") ? fqClass.substring(fqClass.lastIndexOf('.') + 1) : fqClass;
                    String method = result.getMethod() != null ? result.getMethod().getMethodName() : "unknownMethod";

                    WebDriver driver = drivers.hasDriver() ? drivers.get() : null;
                    FailureScreenshots.captureBrowser(simpleClass + "-" + method, driver);
                }
            }
        } catch (Exception error) {
            UiLog.warn("TestNG screenshot capture failed: " + error.getClass().getSimpleName());
        } finally {
            drivers.close();
        }
    }
}
