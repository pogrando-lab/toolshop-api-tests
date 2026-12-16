package com.example.favorites;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FavoriteLoginResponse(@JsonProperty("access_token") String accessToken) {
}
