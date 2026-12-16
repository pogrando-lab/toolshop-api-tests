package com.example.categories;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CategoryMutationResponse(
        @JsonProperty("success") Boolean success
) {
}
