package com.example.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.ObjectMapperConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.util.Collection;

import static io.restassured.config.LogConfig.logConfig;

public final class ApiTestSupport {
    private static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 10_000;
    private static final int DEFAULT_READ_TIMEOUT_MILLIS = 20_000;
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private ApiTestSupport() {
    }

    public static RestAssuredConfig restAssuredConfig(ObjectMapper mapper, String module) {
        int connectTimeout = ApiConfig.timeout(module, "connect", DEFAULT_CONNECT_TIMEOUT_MILLIS);
        int readTimeout = ApiConfig.timeout(module, "read", DEFAULT_READ_TIMEOUT_MILLIS);

        return RestAssured.config()
                .objectMapperConfig(new ObjectMapperConfig().jackson2ObjectMapperFactory(
                        (type, charset) -> mapper))
                .logConfig(logConfig().blacklistHeader("Authorization"))
                .httpClient(HttpClientConfig.httpClientConfig()
                        .setParam("http.connection.timeout", connectTimeout)
                        .setParam("http.socket.timeout", readTimeout)
                        .setParam("http.connection-manager.timeout", (long) connectTimeout));
    }

    public static RequestSpecification baseRequest() {
        return baseRequest(null);
    }

    public static RequestSpecification baseRequest(String module) {
        String uri = baseUri(module);
        RequestSpecification request = new RequestSpecBuilder().setBaseUri(uri).build();
        ApiConfig.register(request, uri);
        return request;
    }

    public static String baseUri(String module) {
        return ApiConfig.baseUri(module);
    }

    public static RequestSpecification jsonRequest(RequestSpecification baseRequest) {
        return jsonRequest(baseRequest, null);
    }

    public static RequestSpecification request(RequestSpecification baseRequest) {
        return RestAssured.given().spec(baseRequest);
    }

    public static RequestSpecification jsonRequest(RequestSpecification baseRequest, String token) {
        return ApiClient.json(baseRequest, token);
    }

    public static RequestSpecification bearerRequest(RequestSpecification baseRequest, String token) {
        return ApiClient.bearer(baseRequest, token);
    }

    public static String login(
            RequestSpecification baseRequest,
            String email,
            String password,
            String role
    ) {
        return AuthTokenManager.login(baseRequest, email, password, role);
    }

    /** Logs in without reusing a cached token, for long-running suites and cleanup. */
    public static String loginFresh(
            RequestSpecification baseRequest,
            String email,
            String password,
            String role
    ) {
        // Retained for source compatibility. The manager returns a cached token while
        // it is safely before expiry and performs a new login only after expiry.
        return AuthTokenManager.login(baseRequest, email, password, role);
    }

    public static String accountSetting(
            String module,
            String role,
            String field,
            String defaultValue
    ) {
        return ApiConfig.accountSetting(module, role, field, defaultValue);
    }

    public static String accountPassword(
            String module,
            String role,
            String email,
            String defaultPassword
    ) {
        return accountSetting(module, role, "password", defaultPassword);
    }

    public static String setting(String property, String environmentVariable, String defaultValue) {
        return ApiConfig.setting(property, environmentVariable, defaultValue);
    }

    public static void assertStatus(Response response, int expectedStatus, String description) {
        ApiAssertions.status(response, expectedStatus, description);
    }

    public static void assertStatus(int actualStatus, int expectedStatus, String responseBody, String description) {
        if (actualStatus != expectedStatus) {
            throw new AssertionError(description + " expected HTTP " + expectedStatus + " but got HTTP " + actualStatus + "; response body omitted");
        }
    }

    public static void assertStatusOneOf(
            int actualStatus,
            Collection<Integer> expectedStatuses,
            String responseBody,
            String description
    ) {
        if (!expectedStatuses.contains(actualStatus)) {
            throw new AssertionError(description + " expected one of " + expectedStatuses + " but got HTTP " + actualStatus + "; response body omitted");
        }
    }

    public static void assertStatusOneOf(
            Response response,
            Collection<Integer> expectedStatuses,
            String description
    ) {
        ApiAssertions.statusIn(response, expectedStatuses, description);
    }

    public static void assertError(
            Response response,
            int expectedStatus,
            String expectedMessage,
            String description
    ) {
        ApiAssertions.error(response, expectedStatus, expectedMessage, description);
    }

    public static String responseBody(Response response) {
        return ApiAssertions.summary(response);
    }

    public static String responseBody(int statusCode, String body) {
        return "HTTP " + statusCode + "; response body omitted";
    }

    public static String unknownId() {
        return "missing-" + java.util.UUID.randomUUID();
    }

    public static String defaultAccountEmail(String role) { return ApiConfig.defaultAccountEmail(role); }
}
