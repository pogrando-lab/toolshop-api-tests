package com.example.favorites;

import com.example.categories.CategoryResponse;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FavoriteProductResponse(
        String id,
        String name,
        String description,
        BigDecimal price,
        @JsonProperty("is_location_offer") Boolean locationOffer,
        @JsonProperty("is_rental") Boolean rental,
        @JsonProperty("in_stock") Boolean inStock,
        @JsonProperty("co2_rating") String co2Rating,
        @JsonProperty("is_eco_friendly") Boolean ecoFriendly,
        FavoriteBrandResponse brand,
        CategoryResponse category,
        @JsonProperty("product_image") FavoriteProductImageResponse productImage
) {
}
