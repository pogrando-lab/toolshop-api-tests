package com.example.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

import java.util.regex.Pattern;

public final class ProductPage extends BasePage {
    private static final Pattern PRICE_PATTERN = Pattern.compile(
            "(?:[$€£]\\s*\\d|\\d+[.,]\\d{2}\\s*(?:[$€£]|USD|EUR))");
    private final By productName = By.cssSelector("[data-test='product-name']");
    private final By price = By.cssSelector("[data-test='product-price'], .product-price, .price");

    public ProductPage(WebDriver driver) {
        super(driver);
    }

    public String name() {
        return visible(productName).getText();
    }

    public boolean hasPrice() {
        if (!driver.findElements(price).isEmpty()) {
            return driver.findElements(price).stream()
                    .anyMatch(element -> element.isDisplayed() && !element.getText().isBlank());
        }
        String bodyText = driver.findElement(By.tagName("body")).getText();
        return PRICE_PATTERN.matcher(bodyText).find();
    }
}
