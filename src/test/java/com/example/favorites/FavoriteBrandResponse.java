package com.example.favorites;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FavoriteBrandResponse(String id, String name, String slug) {
}
