package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InvoiceResponse(
        String id,
        @JsonProperty("user_id") String userId,
        @JsonProperty("invoice_date") String invoiceDate,
        @JsonProperty("invoice_number") String invoiceNumber,
        @JsonProperty("billing_street") String billingStreet,
        @JsonProperty("billing_city") String billingCity,
        @JsonProperty("billing_country") String billingCountry,
        @JsonProperty("billing_state") String billingState,
        @JsonProperty("billing_postal_code") String billingPostalCode,
        @JsonProperty("additional_discount_percentage") BigDecimal additionalDiscountPercentage,
        @JsonProperty("additional_discount_amount") BigDecimal additionalDiscountAmount,
        BigDecimal subtotal,
        BigDecimal total,
        String status,
        @JsonProperty("status_message") String statusMessage,
        @JsonProperty("invoicelines") List<InvoiceLineResponse> invoiceLines,
        @JsonProperty("created_at") String createdAt
) {
}
