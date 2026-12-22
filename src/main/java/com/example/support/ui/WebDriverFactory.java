package com.example.support.ui;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.edge.EdgeDriver;
import org.openqa.selenium.edge.EdgeOptions;
import org.openqa.selenium.firefox.FirefoxDriver;
import org.openqa.selenium.firefox.FirefoxOptions;
import org.openqa.selenium.remote.AbstractDriverOptions;

public final class WebDriverFactory {
    private WebDriverFactory() {
    }

    public static WebDriver create(String browserName) {
        AbstractDriverOptions<?> options = BrowserOptionsFactory.create(browserName);
        if (options instanceof ChromeOptions chrome) {
            return new ChromeDriver(chrome);
        }
        if (options instanceof EdgeOptions edge) {
            return new EdgeDriver(edge);
        }
        if (options instanceof FirefoxOptions firefox) {
            return new FirefoxDriver(firefox);
        }
        throw new IllegalArgumentException("Unsupported options type: " + options.getClass().getName());
    }
}
