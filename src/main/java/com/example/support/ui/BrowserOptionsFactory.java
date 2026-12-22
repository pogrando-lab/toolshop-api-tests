package com.example.support.ui;

import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.edge.EdgeOptions;
import org.openqa.selenium.firefox.FirefoxOptions;
import org.openqa.selenium.remote.AbstractDriverOptions;

import java.util.Locale;

public final class BrowserOptionsFactory {
    private BrowserOptionsFactory() {
    }

    public static AbstractDriverOptions<?> create(String browserName) {
        if (browserName == null || browserName.isBlank()) {
            throw new IllegalArgumentException("UI_BROWSER must not be blank");
        }
        return switch (browserName.toLowerCase(Locale.ROOT)) {
            case "chrome" -> chromeOptions();
            case "edge" -> edgeOptions();
            case "firefox" -> firefoxOptions();
            default -> throw new IllegalArgumentException("Unsupported UI_BROWSER: " + browserName);
        };
    }

    private static ChromeOptions chromeOptions() {
        ChromeOptions options = new ChromeOptions();
        if (UiConfig.headless()) options.addArguments("--headless=new");
        options.addArguments("--window-size=1440,1000", "--no-sandbox", "--disable-dev-shm-usage");
        return options;
    }

    private static EdgeOptions edgeOptions() {
        EdgeOptions options = new EdgeOptions();
        if (UiConfig.headless()) options.addArguments("--headless=new");
        options.addArguments("--window-size=1440,1000");
        return options;
    }

    private static FirefoxOptions firefoxOptions() {
        FirefoxOptions options = new FirefoxOptions();
        if (UiConfig.headless()) options.addArguments("-headless");
        return options;
    }
}
