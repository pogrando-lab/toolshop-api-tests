package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InvoiceLineResponse(
        String id,
        @JsonProperty("invoice_id") String invoiceId,
        @JsonProperty("product_id") String productId,
        @JsonProperty("unit_price") BigDecimal unitPrice,
        @JsonProperty("discount_percentage") BigDecimal discountPercentage,
        @JsonProperty("discounted_price") BigDecimal discountedPrice,
        Integer quantity,
        InvoiceProductResponse product
) {
}
