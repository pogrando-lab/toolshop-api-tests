package com.example.pages;

import com.example.support.ui.UiConfig;
import com.example.support.ui.UiLog;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.FindBy;
import org.openqa.selenium.support.PageFactory;
import org.openqa.selenium.support.ui.ExpectedConditions;

public final class HomePage extends BasePage {
    @FindBy(css = "[data-test='search-query']")
    private WebElement searchInput;

    @FindBy(css = "[data-test='search-submit']")
    private WebElement searchButton;

    public HomePage(WebDriver driver) {
        super(driver);
        PageFactory.initElements(driver, this);
    }

    public HomePage open() {
        UiLog.info("Open storefront");
        driver.get(UiConfig.baseUrl());
        wait.until(ExpectedConditions.visibilityOf(searchInput));
        return this;
    }

    public boolean isLoaded() {
        return wait.until(ExpectedConditions.visibilityOf(searchInput)).isDisplayed();
    }

    public CatalogPage searchFor(String query) {
        UiLog.info("Search product catalog");
        WebElement input = wait.until(ExpectedConditions.visibilityOf(searchInput));
        input.clear();
        input.sendKeys(query);
        wait.until(ExpectedConditions.elementToBeClickable(searchButton)).click();
        return new CatalogPage(driver);
    }
}
