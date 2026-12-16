package com.example.contacts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ContactReplyResponse(
        String message,
        String id,
        @JsonProperty("created_at") String createdAt,
        ContactUserResponse user
) {
}
