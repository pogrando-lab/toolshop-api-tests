package com.example.favorites;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FavoriteWithProductResponse(
        @JsonProperty("product_id") String productId,
        @JsonProperty("user_id") String userId,
        String id,
        FavoriteProductResponse product
) {
}
