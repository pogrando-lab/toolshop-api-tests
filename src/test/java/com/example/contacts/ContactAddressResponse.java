package com.example.contacts;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ContactAddressResponse(
        String street,
        @JsonProperty("house_number") String houseNumber,
        String city,
        String state,
        String country,
        @JsonProperty("postal_code") String postalCode
) {
}
