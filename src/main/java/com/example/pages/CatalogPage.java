package com.example.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;

public final class CatalogPage extends BasePage {
    private final By productNames = By.cssSelector("[data-test='product-name']");

    public CatalogPage(WebDriver driver) {
        super(driver);
    }

    public int resultCount() {
        wait.until(driver -> !driver.findElements(productNames).isEmpty()
                || driver.getPageSource().contains("No results"));
        return driver.findElements(productNames).size();
    }

    public ProductPage openFirst() {
        List<WebElement> products = wait.until(driver -> {
            List<WebElement> found = driver.findElements(productNames);
            return found.isEmpty() ? null : found;
        });
        products.get(0).click();
        return new ProductPage(driver);
    }
}
