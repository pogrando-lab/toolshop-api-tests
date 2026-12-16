package com.example.favorites;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FavoriteProductImageResponse(
        String id,
        @JsonProperty("by_name") String byName,
        @JsonProperty("by_url") String byUrl,
        @JsonProperty("source_name") String sourceName,
        @JsonProperty("source_url") String sourceUrl,
        @JsonProperty("file_name") String fileName,
        String title
) {
}
