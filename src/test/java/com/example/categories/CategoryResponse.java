package com.example.categories;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CategoryResponse(
        String id,
        String name,
        String slug,
        @JsonProperty("parent_id") String parentId,
        @JsonProperty("sub_categories") List<JsonNode> subCategories
) {
}
