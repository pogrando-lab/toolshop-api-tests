package com.example.contacts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ContactMessageResponse(
        String id,
        String name,
        String email,
        String subject,
        String message,
        String status,
        @JsonProperty("created_at") String createdAt,
        @JsonProperty("user_id") String userId
) {
}
