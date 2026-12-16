package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record InvoicePageResponse(
        @JsonProperty("current_page") Integer currentPage,
        List<InvoiceResponse> data,
        Integer from,
        @JsonProperty("last_page") Integer lastPage,
        @JsonProperty("per_page") Integer perPage,
        Integer to,
        Integer total
) {
}
