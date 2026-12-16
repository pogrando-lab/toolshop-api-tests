package com.example.support.ui;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.edge.EdgeDriver;
import org.openqa.selenium.firefox.FirefoxDriver;

import java.util.Locale;

/** Creates browser instances using the configured browser and matching options. */
public final class WebDriverFactory {
    private WebDriverFactory() { }

    public static WebDriver create(String browserName) {
        String browser = browserName.toLowerCase(Locale.ROOT);
        Object options = BrowserOptionsFactory.create(browser);
        return switch (browser) {
            case "chrome" -> new ChromeDriver((org.openqa.selenium.chrome.ChromeOptions) options);
            case "edge" -> new EdgeDriver((org.openqa.selenium.edge.EdgeOptions) options);
            case "firefox" -> new FirefoxDriver((org.openqa.selenium.firefox.FirefoxOptions) options);
            default -> throw new IllegalArgumentException("Unsupported UI_BROWSER: " + browserName);
        };
    }
}
