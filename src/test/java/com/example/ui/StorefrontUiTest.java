package com.example.ui;

import com.example.pages.CatalogPage;
import com.example.pages.HomePage;
import com.example.pages.ProductPage;
import com.example.support.ui.DriverManager;
import com.example.support.ui.TestDataFactory;
import com.example.support.ui.UiLog;
import com.example.support.ui.UiTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(UiTestExtension.class)
class StorefrontUiTest {
    @Test
    void searchAndOpenProduct() {
        HomePage home = new HomePage(DriverManager.instance().get()).open();
        assertTrue(home.isLoaded(), "Storefront search should be visible");

        CatalogPage catalog = home.searchFor(TestDataFactory.searchTerm());
        assertTrue(catalog.resultCount() > 0, "Search should return products");

        ProductPage product = catalog.openFirst();
        assertFalse(product.name().isBlank(), "Product detail should display a name");
        assertTrue(product.hasPrice(), "Product detail should display a price");
        UiLog.info("Search and product details verified");
    }
}
