package com.example.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

public final class ProductPage extends BasePage {
    private final By productName = By.cssSelector("[data-test='product-name']");
    private final By price = By.cssSelector("[data-test='unit-price'], [data-test='product-price']");

    public ProductPage(WebDriver driver) {
        super(driver);
    }

    public String name() {
        return visible(productName).getText();
    }

    public boolean hasPrice() {
        return !visible(price).getText().isBlank();
    }
}
