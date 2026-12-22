package com.example.totp;

import com.example.support.ApiTestSupport;
import com.example.support.ApiConfig;
import com.example.support.TotpGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.AfterClass;
import org.testng.annotations.Test;

import java.util.Map;

import static com.example.support.TestChecks.*;

public class TotpApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static RequestSpecification base;
    private static TestUser user;
    private static final java.util.List<TestUser> createdUsers = new java.util.ArrayList<>();

    @BeforeClass
    static void configure() throws Exception {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "totp");
        base = ApiTestSupport.baseRequest("totp");
        user = registerAndLogin();
        Response setup = ApiTestSupport.bearerRequest(base, user.token()).accept("application/json").post("/totp/setup");
        ApiTestSupport.assertStatus(setup, 200, "Initial POST /totp/setup for isolated test user");
        JsonNode setupBody = json(setup, "Initial POST /totp/setup");
        assertString(setupBody, "secret", setup);
        assertString(setupBody, "qrCodeUrl", setup);
    }

    @AfterClass
    static void cleanupUsers() {
        if (createdUsers.isEmpty()) return;
        String adminEmail = ApiTestSupport.accountSetting("totp", "admin", "email", ApiTestSupport.defaultAccountEmail("admin"));
        String adminPassword = ApiTestSupport.accountPassword("totp", "admin", adminEmail, "");
        String adminToken = ApiTestSupport.login(base, adminEmail, adminPassword, "admin");
        java.util.List<String> errors = new java.util.ArrayList<>();
        try {
            for (TestUser created : createdUsers) {
                Response deleted = com.example.support.TestChecks.retryNetwork(3,
                        () -> ApiTestSupport.bearerRequest(base, adminToken).delete("/users/" + created.id()));
                if (deleted.statusCode() != 204 && deleted.statusCode() != 404)
                    errors.add("DELETE /users/" + created.id() + " returned " + ApiTestSupport.responseBody(deleted));
            }
        } finally {
            createdUsers.clear();
        }
        if (!errors.isEmpty()) throw new AssertionError(String.join("; ", errors));
    }

    @Test
    void setupTotpReturnsSecretOrAlreadyEnabledError() throws Exception {
        Response response = ApiTestSupport.bearerRequest(base, user.token()).accept("application/json").post("/totp/setup");
        ApiTestSupport.assertStatusOneOf(response, java.util.Set.of(200, 400), "POST /totp/setup");
        JsonNode body = json(response, "POST /totp/setup");
        if (response.statusCode() == 200) {
            assertString(body, "secret", response);
            assertString(body, "qrCodeUrl", response);
        } else {
            assertString(body, "error", response);
        }
    }

    @Test
    void setupTotpRequiresAuthentication() throws Exception {
        for (String invalidToken : new String[]{null, "invalid-token"}) {
            Response response = ApiTestSupport.jsonRequest(base, invalidToken).post("/totp/setup");
            assertTrue(response.statusCode() == 401 || response.statusCode() == 403,
                    "POST /totp/setup auth expected 401/403; " + ApiTestSupport.responseBody(response));
        }
    }

    @Test
    void verifyRejectsInvalidAndEmptyCodes() throws Exception {
        for (Map<String, String> payload : java.util.List.of(
                Map.of("access_token", user.token(), "totp", "000000"),
                Map.of("access_token", user.token(), "totp", "123456"),
                Map.of("access_token", user.token(), "totp", ""))) {
            Response response = ApiTestSupport.jsonRequest(base, user.token()).body(payload).post("/totp/verify");
            ApiTestSupport.assertStatusOneOf(response, java.util.Set.of(400, 422), "POST /totp/verify invalid code");
            JsonNode body = json(response, "POST /totp/verify invalid code");
            if (response.statusCode() == 400) assertString(body, "error", response);
            else assertValidationError(body, response);
        }
    }

    @Test
    void verifyRequiresAuthenticationAndValidJson() throws Exception {
        Map<String, String> payload = Map.of("access_token", user.token(), "totp", "000000");
        for (String invalidToken : new String[]{null, "invalid-token"}) {
            Response response = ApiTestSupport.jsonRequest(base, invalidToken).body(payload).post("/totp/verify");
            assertTrue(response.statusCode() == 401 || response.statusCode() == 403,
                    "POST /totp/verify auth expected 401/403; " + ApiTestSupport.responseBody(response));
        }
        Response empty = ApiTestSupport.jsonRequest(base, user.token()).body(Map.of()).post("/totp/verify");
        ApiTestSupport.assertStatusOneOf(empty, java.util.Set.of(400, 422), "POST /totp/verify empty body");
        JsonNode emptyBody = json(empty, "POST /totp/verify empty body");
        if (empty.statusCode() == 400) assertString(emptyBody, "error", empty);
        else assertValidationError(emptyBody, empty);
    }

    @Test
    void enablesTotpForIsolatedUserAndRejectsRepeatedSetup() throws Exception {
        TestUser isolated = registerAndLogin();
        Response setup = ApiTestSupport.bearerRequest(base, isolated.token()).accept("application/json").post("/totp/setup");
        ApiTestSupport.assertStatus(setup, 200, "POST /totp/setup for activation");
        JsonNode setupBody = json(setup, "POST /totp/setup for activation");
        assertString(setupBody, "secret", setup);
        assertString(setupBody, "qrCodeUrl", setup);
        String code = TotpGenerator.generate(setupBody.path("secret").asText(), System.currentTimeMillis() / 30_000L);
        Response verify = ApiTestSupport.jsonRequest(base, isolated.token())
                .body(Map.of("access_token", isolated.token(), "totp", code)).post("/totp/verify");
        ApiTestSupport.assertStatus(verify, 200, "POST /totp/verify generated TOTP");
        JsonNode body = json(verify, "POST /totp/verify generated TOTP");
        assertEquals("TOTP enabled successfully", body.path("message").asText(), ApiTestSupport.responseBody(verify));

        Response repeatedSetup = ApiTestSupport.bearerRequest(base, isolated.token()).accept("application/json").post("/totp/setup");
        ApiTestSupport.assertStatus(repeatedSetup, 400, "Repeated POST /totp/setup after activation");
        JsonNode repeatedBody = json(repeatedSetup, "Repeated POST /totp/setup after activation");
        assertString(repeatedBody, "error", repeatedSetup);
        assertTrue(repeatedBody.path("error").asText().toLowerCase().contains("totp"),
                "Expected TOTP already enabled error; " + ApiTestSupport.responseBody(repeatedSetup));
    }

    private static TestUser registerAndLogin() {
        String email = "totp." + java.util.UUID.randomUUID() + "@example.com";
        String password = ApiConfig.testPasswordFor(email);
        Map<String, Object> address = Map.of(
                "street", "Test Street", "house_number", "1", "city", "Test City",
                "state", "Test State", "country", "Test Country", "postal_code", "12345");
        Map<String, Object> registration = Map.of(
                "first_name", "Totp", "last_name", "Test", "email", email,
                "password", password, "address", address, "phone", "1234567890", "dob", "1990-01-01");
        Response created = ApiTestSupport.jsonRequest(base).body(registration).post("/users/register");
        ApiTestSupport.assertStatus(created, 201, "POST /users/register isolated TOTP user");
        String id = created.jsonPath().getString("id");
        assertNotNull(id, "User registration returned no id; " + ApiTestSupport.responseBody(created));
        String accessToken = ApiTestSupport.login(base, email, password, "totp-isolated-" + id);
        TestUser result = new TestUser(id, email, accessToken);
        createdUsers.add(result);
        return result;
    }

    private record TestUser(String id, String email, String token) {}

    private static JsonNode json(Response response, String description) throws Exception {
        try {
            JsonNode body = MAPPER.readTree(response.asString());
            assertTrue(body != null && body.isObject(), description + " did not return a JSON object; " + ApiTestSupport.responseBody(response));
            return body;
        } catch (Exception exception) {
            throw new AssertionError(description + " returned invalid JSON; " + ApiTestSupport.responseBody(response), exception);
        }
    }

    private static void assertString(JsonNode body, String field, Response response) {
        assertTrue(body.path(field).isTextual() && !body.path(field).asText().isBlank(),
                "Expected non-empty string field " + field + "; " + ApiTestSupport.responseBody(response));
    }

    private static void assertValidationError(JsonNode body, Response response) {
        assertTrue(body.path("errors").isObject() && body.path("errors").has("totp"),
                "Expected totp validation error; " + ApiTestSupport.responseBody(response));
        assertTrue(body.path("message").isTextual() && !body.path("message").asText().isBlank(),
                "Expected validation message; " + ApiTestSupport.responseBody(response));
    }
}
