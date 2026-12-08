package com.example.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.ObjectMapperConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.filter.log.ErrorLoggingFilter;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static io.restassured.config.LogConfig.logConfig;

public final class ApiTestSupport {
    private static final String DEFAULT_BASE_URI = "https://api.practicesoftwaretesting.com";
    private static final String CUSTOMER_THREE_EMAIL = "customer3@practicesoftwaretesting.com";
    private static final String CUSTOMER_THREE_PASSWORD = "pass123";
    private static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 10_000;
    private static final int DEFAULT_READ_TIMEOUT_MILLIS = 20_000;
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();
    private static final Map<LoginKey, String> LOGIN_TOKENS = new ConcurrentHashMap<>();

    private ApiTestSupport() {
    }

    public static RestAssuredConfig restAssuredConfig(ObjectMapper mapper, String module) {
        int connectTimeout = timeout(module, "connect", DEFAULT_CONNECT_TIMEOUT_MILLIS);
        int readTimeout = timeout(module, "read", DEFAULT_READ_TIMEOUT_MILLIS);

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
        return new RequestSpecBuilder()
                .setBaseUri(baseUri(module))
                .addFilter(new ErrorLoggingFilter())
                .build();
    }

    public static String baseUri(String module) {
        String baseUri = setting("api.baseUri", "API_BASE_URI", DEFAULT_BASE_URI);
        if (module != null) {
            String moduleBaseUri = setting(module + ".baseUri", envName(module, "BASE_URI"), "");
            if (!moduleBaseUri.isBlank()) {
                baseUri = moduleBaseUri;
            }
        }
        return baseUri;
    }

    public static RequestSpecification jsonRequest(RequestSpecification baseRequest) {
        return jsonRequest(baseRequest, null);
    }

    public static RequestSpecification request(RequestSpecification baseRequest) {
        return RestAssured.given().spec(baseRequest);
    }

    public static RequestSpecification jsonRequest(RequestSpecification baseRequest, String token) {
        RequestSpecification request = request(baseRequest)
                .contentType(ContentType.JSON)
                .accept(ContentType.JSON);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request;
    }

    public static RequestSpecification bearerRequest(RequestSpecification baseRequest, String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Bearer token must not be blank");
        }
        return io.restassured.RestAssured.given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + token);
    }

    public static String login(
            RequestSpecification baseRequest,
            String email,
            String password,
            String role
    ) {
        LoginKey key = new LoginKey(baseRequest, role, email);
        return LOGIN_TOKENS.computeIfAbsent(key, ignored -> {
            Response response = jsonRequest(baseRequest)
                    .body(Map.of("email", email, "password", password))
                    .post("/users/login")
                    .then()
                    .extract()
                    .response();
            assertStatus(response, 200, "POST /users/login as " + role);
            String token = response.jsonPath().getString("access_token");
            if (token == null || token.isBlank()) {
                throw new AssertionError("POST /users/login as " + role
                        + " returned no access_token; " + responseBody(response));
            }
            return token;
        });
    }

    public static String accountSetting(
            String module,
            String role,
            String field,
            String defaultValue
    ) {
        String global = setting(
                "api." + role + "." + field,
                envName("API", role, field),
                defaultValue);
        return setting(module + "." + role + "." + field, envName(module, role, field), global);
    }

    public static String accountPassword(
            String module,
            String role,
            String email,
            String defaultPassword
    ) {
        String fallback = "user".equals(role) && CUSTOMER_THREE_EMAIL.equalsIgnoreCase(email)
                ? CUSTOMER_THREE_PASSWORD
                : defaultPassword;
        return accountSetting(module, role, "password", fallback);
    }

    public static String setting(String property, String environmentVariable, String defaultValue) {
        String fromProperty = System.getProperty(property);
        if (fromProperty != null && !fromProperty.isBlank()) {
            return fromProperty;
        }
        String fromEnvironment = System.getenv(environmentVariable);
        return fromEnvironment == null || fromEnvironment.isBlank() ? defaultValue : fromEnvironment;
    }

    public static void assertStatus(Response response, int expectedStatus, String description) {
        if (response.statusCode() != expectedStatus) {
            throw new AssertionError(description + " expected HTTP " + expectedStatus + " but got HTTP "
                    + response.statusCode() + "; " + responseBody(response));
        }
    }

    public static void assertStatus(int actualStatus, int expectedStatus, String responseBody, String description) {
        if (actualStatus != expectedStatus) {
            throw new AssertionError(description + " expected HTTP " + expectedStatus + " but got HTTP "
                    + actualStatus + "; response body: " + responseBody);
        }
    }

    public static void assertStatusOneOf(
            int actualStatus,
            Collection<Integer> expectedStatuses,
            String responseBody,
            String description
    ) {
        if (!expectedStatuses.contains(actualStatus)) {
            throw new AssertionError(description + " expected one of " + expectedStatuses
                    + " but got HTTP " + actualStatus + "; response body: " + responseBody);
        }
    }

    public static void assertStatusOneOf(
            Response response,
            Collection<Integer> expectedStatuses,
            String description
    ) {
        if (!expectedStatuses.contains(response.statusCode())) {
            throw new AssertionError(description + " expected one of " + expectedStatuses
                    + " but got HTTP " + response.statusCode() + "; " + responseBody(response));
        }
    }

    public static void assertError(
            Response response,
            int expectedStatus,
            String expectedMessage,
            String description
    ) {
        assertStatus(response, expectedStatus, description);
        JsonNode body;
        try {
            body = JSON_MAPPER.readTree(response.asString());
        } catch (Exception exception) {
            throw new AssertionError(description + " returned a non-JSON error; " + responseBody(response),
                    exception);
        }
        JsonNode message = body == null ? null : body.get("message");
        if (message == null || !expectedMessage.equals(message.asText())) {
            throw new AssertionError(description + " expected message \"" + expectedMessage
                    + "\"; " + responseBody(response));
        }
    }

    public static String responseBody(Response response) {
        return "HTTP " + response.statusCode() + "; response body: " + response.asString();
    }

    public static String responseBody(int statusCode, String body) {
        return "HTTP " + statusCode + "; response body: " + body;
    }

    public static String unknownId() {
        return "missing-" + java.util.UUID.randomUUID();
    }

    private static int timeout(String module, String direction, int defaultValue) {
        String property = module + "." + direction + ".timeout.ms";
        String environmentVariable = envName(module, direction, "TIMEOUT_MS");
        String global = setting(
                "api." + direction + ".timeout.ms",
                envName("API", direction, "TIMEOUT_MS"),
                Integer.toString(defaultValue));
        String value = setting(property, environmentVariable, global);
        try {
            int parsed = Integer.parseInt(value);
            if (parsed > 0) {
                return parsed;
            }
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(property + " must be a positive integer, got: " + value, exception);
        }
        throw new IllegalArgumentException(property + " must be greater than zero, got: " + value);
    }

    private static String envName(String... parts) {
        return String.join("_", parts).replace('.', '_').toUpperCase();
    }

    private record LoginKey(RequestSpecification request, String role, String email) {
    }
}
