package com.example.pages;

import com.example.support.ui.UiConfig;
import com.example.support.ui.UiLog;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

public final class HomePage extends BasePage {
    private final By searchInput = By.cssSelector("[data-test='search-query']");
    private final By searchButton = By.cssSelector("[data-test='search-submit']");

    public HomePage(WebDriver driver) {
        super(driver);
    }

    public HomePage open() {
        UiLog.info("Open storefront");
        driver.get(UiConfig.baseUrl());
        visible(searchInput);
        return this;
    }

    public boolean isLoaded() {
        return visible(searchInput).isDisplayed();
    }

    public CatalogPage searchFor(String query) {
        UiLog.info("Search product catalog");
        type(searchInput, query);
        click(searchButton);
        return new CatalogPage(driver);
    }
}
