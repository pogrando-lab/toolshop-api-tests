package com.example.contacts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ContactUserResponse(
        @JsonProperty("first_name") String firstName,
        @JsonProperty("last_name") String lastName,
        ContactAddressResponse address,
        String phone,
        String dob,
        String email,
        String id,
        String provider,
        @JsonProperty("totp_enabled") Boolean totpEnabled,
        Boolean enabled,
        @JsonProperty("failed_login_attempts") Integer failedLoginAttempts,
        @JsonProperty("created_at") String createdAt
) {
}
