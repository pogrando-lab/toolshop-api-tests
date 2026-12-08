package com.example.categories;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CategoryTreeQueryRequest(
        @JsonProperty("by_category_slug") String byCategorySlug
) {
}
