package com.example.support.ui;

import com.example.support.FailureScreenshots;
import org.openqa.selenium.WebDriver;

import java.nio.file.Path;

public final class UiScreenshots {
    private UiScreenshots() { }

    public static Path capture(String testName, WebDriver driver) throws Exception {
        Path screenshot = FailureScreenshots.captureBrowser(testName, driver);
        UiLog.error("Failure screenshot saved: " + screenshot.getFileName());
        return screenshot;
    }
}
