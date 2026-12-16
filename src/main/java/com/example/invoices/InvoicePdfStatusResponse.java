package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InvoicePdfStatusResponse(
        @JsonAlias({"pdf_status", "pdf_generation_status"}) String status
) {
}
