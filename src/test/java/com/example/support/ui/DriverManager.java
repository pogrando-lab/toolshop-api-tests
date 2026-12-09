package com.example.support.ui;

import org.openqa.selenium.WebDriver;

/** Singleton lifecycle manager with one driver per executing thread. */
public final class DriverManager {
    private static final DriverManager INSTANCE = new DriverManager();
    private final ThreadLocal<WebDriver> drivers = new ThreadLocal<>();

    private DriverManager() { }

    public static DriverManager instance() {
        return INSTANCE;
    }

    public WebDriver get() {
        WebDriver driver = drivers.get();
        if (driver == null) {
            driver = WebDriverFactory.create(UiConfig.browser());
            drivers.set(driver);
        }
        return driver;
    }

    public boolean hasDriver() {
        return drivers.get() != null;
    }

    public void close() {
        WebDriver driver = drivers.get();
        if (driver == null) return;
        try {
            driver.quit();
        } finally {
            drivers.remove();
        }
    }
}
