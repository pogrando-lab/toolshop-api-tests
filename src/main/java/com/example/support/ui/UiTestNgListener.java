package com.example.support.ui;

import com.example.support.FailureScreenshots;
import org.openqa.selenium.WebDriver;
import org.testng.IConfigurationListener;
import org.testng.ITestListener;
import org.testng.ITestResult;
import org.testng.SkipException;

/** Captures a browser screenshot or diagnostic failure PNG for TestNG failures before closing the session. */
public final class UiTestNgListener implements ITestListener, IConfigurationListener {
    private static final String CAPTURED_ATTR = "failureScreenshotCaptured";
    private final DriverManager drivers = DriverManager.instance();

    @Override
    public void onTestFailure(ITestResult result) {
        captureAndClose(result, "FAILED");
    }

    @Override
    public void onConfigurationFailure(ITestResult result) {
        captureAndClose(result, "CONFIG_ERROR");
    }

    @Override
    public void onTestSuccess(ITestResult result) {
        drivers.close();
    }

    @Override
    public void onTestSkipped(ITestResult result) {
        drivers.close();
    }

    private void captureAndClose(ITestResult result, String defaultStatus) {
        try {
            Throwable cause = result.getThrowable();
            if (cause instanceof SkipException) {
                return;
            }
            synchronized (result) {
                if (Boolean.TRUE.equals(result.getAttribute(CAPTURED_ATTR))) {
                    return;
                }
                result.setAttribute(CAPTURED_ATTR, Boolean.TRUE);
            }
            String fqClass = result.getTestClass() != null ? result.getTestClass().getName() : "UnknownClass";
            String simpleClass = fqClass.contains(".")
                    ? fqClass.substring(fqClass.lastIndexOf('.') + 1)
                    : fqClass;
            String method = result.getMethod() != null ? result.getMethod().getMethodName() : "unknownMethod";
            String fileLabel = simpleClass + "-" + method;
            String displayTitle = fqClass + "#" + method + "()";
            String status = (cause instanceof AssertionError) ? "FAILED" : defaultStatus;

            WebDriver driver = drivers.hasDriver() ? drivers.get() : null;
            FailureScreenshots.captureBrowserOrCard(fileLabel, displayTitle, status, cause, driver);
        } catch (Exception error) {
            UiLog.warn("TestNG screenshot capture failed: " + error.getClass().getSimpleName());
        } finally {
            drivers.close();
        }
    }
}
