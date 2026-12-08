package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InvoiceStatusRequest(
        String status,
        @JsonProperty("status_message") String statusMessage
) {
}
