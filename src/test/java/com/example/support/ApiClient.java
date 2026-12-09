package com.example.support;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;

public final class ApiClient {
    private ApiClient() { }
    public static RequestSpecification request(RequestSpecification base) { return RestAssured.given().spec(base); }
    public static RequestSpecification json(RequestSpecification base, String token) {
        RequestSpecification r = request(base).contentType(ContentType.JSON).accept(ContentType.JSON);
        return token == null ? r : r.header("Authorization", "Bearer " + token);
    }
    public static RequestSpecification bearer(RequestSpecification base, String token) {
        if (token == null || token.isBlank()) throw new IllegalArgumentException("Bearer token must not be blank");
        return request(base).header("Authorization", "Bearer " + token);
    }
}
