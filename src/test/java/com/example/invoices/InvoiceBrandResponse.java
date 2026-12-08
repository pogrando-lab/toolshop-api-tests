package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InvoiceBrandResponse(String id, String name, String slug) {
}
