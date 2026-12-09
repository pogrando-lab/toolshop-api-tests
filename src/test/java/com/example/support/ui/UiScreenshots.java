package com.example.support.ui;

import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class UiScreenshots {
    private static final Path DIRECTORY = Path.of("target", "ui-screenshots");
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private UiScreenshots() { }

    public static Path capture(String testName, WebDriver driver) throws Exception {
        Files.createDirectories(DIRECTORY);
        String safeName = testName.replaceAll("[^A-Za-z0-9._-]", "_");
        Path screenshot = DIRECTORY.resolve(safeName + "-"
                + LocalDateTime.now().format(TIMESTAMP) + ".png");
        Files.write(screenshot, ((TakesScreenshot) driver).getScreenshotAs(OutputType.BYTES));
        UiLog.error("Failure screenshot saved: " + screenshot.getFileName());
        return screenshot;
    }
}
