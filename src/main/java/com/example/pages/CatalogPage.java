package com.example.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;

public final class CatalogPage extends BasePage {
    private final By productNames = By.cssSelector("[data-test='product-name']");
    private final By noResults = By.cssSelector("[data-test='no-results']");

    public CatalogPage(WebDriver driver) {
        super(driver);
    }

    public int resultCount() {
        return wait.until(d -> {
            List<WebElement> products = d.findElements(productNames);
            if (!products.isEmpty()) {
                return products.size();
            }
            if (!d.findElements(noResults).isEmpty()) {
                return 0;
            }
            return null;
        });
    }

    public ProductPage openFirst() {
        List<WebElement> products = wait.until(d -> {
            List<WebElement> found = d.findElements(productNames);
            return found.isEmpty() ? null : found;
        });
        products.get(0).click();
        return new ProductPage(driver);
    }
}
