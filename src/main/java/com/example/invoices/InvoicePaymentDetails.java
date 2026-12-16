package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InvoicePaymentDetails(
        @JsonProperty("bank_name") String bankName,
        @JsonProperty("account_name") String accountName,
        @JsonProperty("account_number") String accountNumber
) {
}
