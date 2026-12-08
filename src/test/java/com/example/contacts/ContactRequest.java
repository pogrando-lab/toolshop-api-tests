package com.example.contacts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ContactRequest(
        String name,
        String email,
        String subject,
        String message
) {
}
