package com.example.ui;

import com.example.pages.CatalogPage;
import com.example.pages.HomePage;
import com.example.pages.ProductPage;
import com.example.support.ui.DriverManager;
import com.example.support.ui.TestDataFactory;
import com.example.support.ui.UiLog;
import com.example.support.ui.UiTestNgListener;
import org.testng.Assert;
import org.testng.annotations.Listeners;
import org.testng.annotations.Test;

/** TestNG entry point for the storefront scenario listed in testng.xml. */
@Listeners(UiTestNgListener.class)
public class StorefrontTestNg {
    @Test
    public void searchCatalogAndOpenProduct() {
        UiLog.info("TestNG: verify storefront search and product details");
        HomePage home = new HomePage(DriverManager.instance().get()).open();
        Assert.assertTrue(home.isLoaded(), "Storefront search should be visible");

        CatalogPage catalog = home.searchFor(TestDataFactory.searchTerm());
        Assert.assertTrue(catalog.resultCount() > 0, "Search should return at least one product");

        ProductPage product = catalog.openFirst();
        Assert.assertFalse(product.name().isBlank(), "Product detail should display a name");
        Assert.assertTrue(product.hasPrice(), "Product detail should display a price");
        UiLog.info("TestNG: product details verified");
    }
}
