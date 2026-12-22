package com.example.support;

import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class FailureScreenshots {
    private static final DateTimeFormatter NAME_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private FailureScreenshots() {
    }

    public static Path captureBrowser(String testName, WebDriver driver) throws IOException {
        if (!(driver instanceof TakesScreenshot screenshot)) {
            return null;
        }

        byte[] png = screenshot.getScreenshotAs(OutputType.BYTES);
        if (png == null || png.length == 0) {
            return null;
        }

        Path directory = directory();
        Files.createDirectories(directory);
        String thread = safeName(Thread.currentThread().getName() + "-" + Thread.currentThread().getId());
        String name = safeName(testName) + "-" + thread + "-" + LocalDateTime.now().format(NAME_TIME) + ".png";
        Path target = directory.resolve(name);
        Files.write(target, png);
        return target;
    }

    public static Path directory() {
        String configured = ApiConfig.setting(
                "failure.screenshots.dir",
                "FAILURE_SCREENSHOTS_DIR",
                ""
        );
        return configured == null || configured.isBlank()
                ? Path.of("artifacts", "failure-screenshots")
                : Path.of(configured.trim());
    }

    private static String safeName(String value) {
        String name = value == null ? "unknown-test" : value.replaceAll("[^A-Za-z0-9._-]+", "_");
        return name.isBlank() ? "unknown-test" : name;
    }
}
