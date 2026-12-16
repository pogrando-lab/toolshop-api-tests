package com.example.carts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CartItemRequest(
        @JsonProperty("product_id") String productId,
        @JsonProperty("quantity") int quantity
) {
}
