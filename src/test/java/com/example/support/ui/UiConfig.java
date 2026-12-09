package com.example.support.ui;

import com.example.support.ApiConfig;

import java.time.Duration;

public final class UiConfig {
    private UiConfig() { }

    public static String baseUrl() {
        return value("ui.baseUrl", "UI_BASE_URL", "https://practicesoftwaretesting.com");
    }

    public static String browser() {
        return value("ui.browser", "UI_BROWSER", "chrome");
    }

    public static boolean headless() {
        return Boolean.parseBoolean(value("ui.headless", "UI_HEADLESS", "true"));
    }

    public static Duration timeout() {
        long seconds = Long.parseLong(value("ui.timeout.seconds", "UI_TIMEOUT_SECONDS", "15"));
        if (seconds < 1) throw new IllegalArgumentException("UI_TIMEOUT_SECONDS must be positive");
        return Duration.ofSeconds(seconds);
    }

    private static String value(String property, String environment, String fallback) {
        return ApiConfig.setting(property, environment, fallback);
    }
}
