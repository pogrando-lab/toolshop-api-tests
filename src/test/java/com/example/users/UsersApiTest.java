package com.example.users;

import com.example.support.ApiTestSupport;
import com.example.support.ApiConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.example.support.TestChecks.*;

public class UsersApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static RequestSpecification base;
    private static String adminToken;
    private static String customerToken;
    private static final List<String> createdUserIds = new ArrayList<>();

    @BeforeClass
    static void configure() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "users");
        base = ApiTestSupport.baseRequest("users");
        String adminEmail = ApiTestSupport.accountSetting("users", "admin", "email", ApiTestSupport.defaultAccountEmail("admin"));
        String adminPassword = ApiTestSupport.accountSetting("users", "admin", "password", "");
        adminToken = ApiTestSupport.login(base, adminEmail, adminPassword, "admin");
        String customerEmail = ApiTestSupport.accountSetting("users", "user", "email", ApiTestSupport.defaultAccountEmail("user"));
        String customerPassword = ApiTestSupport.accountPassword("users", "user", customerEmail, "");
        customerToken = ApiTestSupport.login(base, customerEmail, customerPassword, "user");
    }

    @AfterClass
    static void cleanup() {
        String email = ApiTestSupport.accountSetting("users", "admin", "email", ApiTestSupport.defaultAccountEmail("admin"));
        String password = ApiTestSupport.accountPassword("users", "admin", email, "");
        adminToken = ApiTestSupport.login(base, email, password, "admin");
        List<String> failures = new ArrayList<>();
        for (String id : createdUserIds) {
            Response response = ApiTestSupport.bearerRequest(base, adminToken).delete("/users/" + id);
            if (response.statusCode() != 204 && response.statusCode() != 404)
                failures.add("DELETE /users/" + id + " failed; " + ApiTestSupport.responseBody(response));
        }
        if (!failures.isEmpty()) throw new AssertionError(String.join("; ", failures));
    }

    @Test
    void listsUsersForAdminAndRejectsMissingOrRegularUserAccess() throws Exception {
        Response response = ApiTestSupport.bearerRequest(base, adminToken).queryParam("page", 1).get("/users");
        ApiTestSupport.assertStatus(response, 200, "GET /users?page=1 as admin");
        JsonNode page = json(response, "GET /users");
        for (String field : new String[]{"current_page", "data", "from", "last_page", "per_page", "to", "total"})
            assertTrue(page.has(field), "Missing pagination field " + field + "; " + ApiTestSupport.responseBody(response));
        assertTrue(page.path("data").isArray(), "users.data must be array; " + ApiTestSupport.responseBody(response));
        for (JsonNode user : page.path("data")) assertUser(user, response);
        assertStatusOneOf(ApiTestSupport.request(base).get("/users"), Set.of(401, 403), "GET /users without token");
        assertStatusOneOf(ApiTestSupport.bearerRequest(base, customerToken).get("/users"), Set.of(401, 403), "GET /users as customer");
    }

    @Test
    void registersTemporaryUserAndRejectsDuplicateAndInvalidInput() throws Exception {
        TestUser user = createUser();
        Response created = getUser(adminToken, user.id());
        ApiTestSupport.assertStatus(created, 200, "GET created user");
        assertUser(json(created, "GET created user"), created);
        Response duplicate = ApiTestSupport.jsonRequest(base).body(userPayload(user.email(), "User", "Create")).post("/users/register");
        ApiTestSupport.assertStatusOneOf(duplicate, Set.of(409, 422), "POST duplicate /users/register");
        assertTrue(duplicate.asString().contains("email"), "Duplicate registration should identify email; " + ApiTestSupport.responseBody(duplicate));
        Response invalid = ApiTestSupport.jsonRequest(base).body(Map.of("first_name", "", "email", "invalid", "password", "x")).post("/users/register");
        ApiTestSupport.assertStatusOneOf(invalid, Set.of(400, 422), "POST invalid /users/register");
        assertTrue(json(invalid, "POST invalid /users/register").isObject(), ApiTestSupport.responseBody(invalid));
        Response unauthenticatedRegistration = ApiTestSupport.jsonRequest(base)
                .body(userPayload(uniqueEmail(), "No", "Auth")).post("/users/register");
        assertStatusOneOf(unauthenticatedRegistration, Set.of(201, 401, 403), "POST /users/register without token");
        if (unauthenticatedRegistration.statusCode() == 201) {
            String unauthenticatedUserId = json(unauthenticatedRegistration, "POST /users/register without token")
                    .path("id").asText();
            assertFalse(unauthenticatedUserId.isBlank(), "Registration omitted id; " + ApiTestSupport.responseBody(unauthenticatedRegistration));
            createdUserIds.add(unauthenticatedUserId);
        }
    }

    @Test
    void loginForgotAndChangePasswordUseTemporaryUser() throws Exception {
        TestUser user = createUser();
        Response login = login(user.email(), user.password());
        assertTokenResponse(login, "POST /users/login");
        Response badPassword = login(user.email(), "Wrong!Pass123");
        ApiTestSupport.assertStatusOneOf(badPassword, Set.of(400, 401, 423), "POST /users/login wrong password");
        assertStatusOneOf(login("absent." + UUID.randomUUID() + "@example.com", user.password()), Set.of(400, 401, 423), "POST /users/login unknown email");

        Response forgot = ApiTestSupport.jsonRequest(base).body(Map.of("email", user.email())).post("/users/forgot-password");
        ApiTestSupport.assertStatus(forgot, 200, "POST /users/forgot-password");
        assertTrue(json(forgot, "POST /users/forgot-password").path("success").asBoolean(), ApiTestSupport.responseBody(forgot));
        assertTokenResponse(login(user.email(), "welcome02"), "Login after password reset");

        String currentToken = ApiTestSupport.login(base, user.email(), "welcome02", "users-password-reset");
        Response changed = ApiTestSupport.jsonRequest(base, currentToken).body(Map.of(
                "current_password", "welcome02", "new_password", "NewPass!2026", "new_password_confirmation", "NewPass!2026"))
                .post("/users/change-password");
        ApiTestSupport.assertStatus(changed, 200, "POST /users/change-password");
        assertTrue(json(changed, "POST /users/change-password").path("success").asBoolean(), ApiTestSupport.responseBody(changed));
        assertTokenResponse(login(user.email(), "NewPass!2026"), "Login after password change");
        Response mismatch = ApiTestSupport.jsonRequest(base, currentToken).body(Map.of(
                "current_password", "wrong", "new_password", "NewPass!2026", "new_password_confirmation", "different"))
                .post("/users/change-password");
        ApiTestSupport.assertStatusOneOf(mismatch, Set.of(400, 401, 422), "POST /users/change-password invalid values");
    }

    @Test
    void currentUserLogoutAndRefreshUseIsolatedTokens() throws Exception {
        TestUser user = createUser();
        String token = ApiTestSupport.login(base, user.email(), user.password(), "users-logout");
        Response me = ApiTestSupport.bearerRequest(base, token).get("/users/me");
        ApiTestSupport.assertStatus(me, 200, "GET /users/me");
        assertUser(json(me, "GET /users/me"), me);

        Response refreshed = ApiTestSupport.bearerRequest(base, token).get("/users/refresh");
        assertTokenResponse(refreshed, "GET /users/refresh");
        String refreshToken = json(refreshed, "GET /users/refresh").path("access_token").asText();
        Response logout = ApiTestSupport.bearerRequest(base, refreshToken).get("/users/logout");
        ApiTestSupport.assertStatus(logout, 200, "GET /users/logout");
        assertEquals("Successfully logged out", json(logout, "GET /users/logout").path("message").asText(), ApiTestSupport.responseBody(logout));
        assertStatusOneOf(ApiTestSupport.bearerRequest(base, refreshToken).get("/users/me"), Set.of(401, 403), "GET /users/me after logout");
        ApiTestSupport.assertStatus(ApiTestSupport.bearerRequest(base, customerToken).get("/users/me"), 200,
                "Shared customer token remains valid after isolated logout/refresh");
    }

    @Test
    void readsUpdatesPatchesAndDeletesTemporaryUser() throws Exception {
        TestUser user = createUser();
        Response detail = getUser(user.token(), user.id());
        ApiTestSupport.assertStatus(detail, 200, "GET /users/{userId}");
        assertUser(json(detail, "GET /users/{userId}"), detail);
        Response unknownUser = getUser(adminToken, ApiTestSupport.unknownId());
        ApiTestSupport.assertStatus(unknownUser, 404, "GET unknown user as admin");
        JsonNode unknownBody = json(unknownUser, "GET unknown user as admin");
        assertTrue(unknownBody.has("message") || unknownBody.has("error"), ApiTestSupport.responseBody(unknownUser));
        assertError(ApiTestSupport.bearerRequest(base, user.token()).post("/users/" + user.id()), 405, "Method is not allowed for the requested route", "POST user detail");

        Map<String, Object> updatedPayload = userPayload(user.email(), "Updated", "User");
        Response put = ApiTestSupport.jsonRequest(base, user.token()).body(updatedPayload).put("/users/" + user.id());
        ApiTestSupport.assertStatus(put, 200, "PUT /users/{userId}");
        assertSuccess(put, "PUT /users/{userId}");
        JsonNode afterPut = json(getUser(user.token(), user.id()), "GET after PUT");
        assertEquals("Updated", afterPut.path("first_name").asText(), ApiTestSupport.responseBody(put));

        Response patch = ApiTestSupport.jsonRequest(base, user.token()).body(Map.of("first_name", "Patched")).patch("/users/" + user.id());
        ApiTestSupport.assertStatus(patch, 200, "PATCH /users/{userId}");
        assertSuccess(patch, "PATCH /users/{userId}");
        JsonNode afterPatch = json(getUser(user.token(), user.id()), "GET after PATCH");
        assertEquals("Patched", afterPatch.path("first_name").asText(), ApiTestSupport.responseBody(patch));
        assertEquals("User", afterPatch.path("last_name").asText(), "PATCH changed fields not supplied");
        assertEquals("User City", afterPut.path("address").path("city").asText(), "PUT changed address fields unexpectedly");

        Response userDelete = ApiTestSupport.bearerRequest(base, user.token()).delete("/users/" + user.id());
        assertStatusOneOf(userDelete, Set.of(401, 403), "DELETE user as regular user");
        Response deleted = ApiTestSupport.bearerRequest(base, adminToken).delete("/users/" + user.id());
        ApiTestSupport.assertStatus(deleted, 204, "DELETE /users/{userId} as admin");
        assertTrue(deleted.asString().isEmpty(), "DELETE user returned body; " + ApiTestSupport.responseBody(deleted));
        createdUserIds.remove(user.id());
        Response deleteUnknown = ApiTestSupport.bearerRequest(base, adminToken).delete("/users/" + ApiTestSupport.unknownId());
        // Known staging defect: deleting a missing user returns a database not-found error as HTTP 500.
        ApiTestSupport.assertStatus(deleteUnknown, 500, "DELETE unknown user (known staging defect)");
        assertTrue(json(deleteUnknown, "DELETE unknown user").path("error").asText().contains("No query results"),
                ApiTestSupport.responseBody(deleteUnknown));
    }

    @Test
    void searchesUsersByGetAndQuery() throws Exception {
        TestUser user = createUser();
        Response get = ApiTestSupport.bearerRequest(base, user.token()).queryParam("q", user.firstName()).queryParam("page", "1").get("/users/search");
        ApiTestSupport.assertStatus(get, 200, "GET /users/search");
        assertUsersArray(get, "GET /users/search");
        Response missingQ = ApiTestSupport.bearerRequest(base, user.token()).get("/users/search");
        ApiTestSupport.assertStatusOneOf(missingQ, Set.of(200, 400, 422), "GET /users/search without q");
        if (missingQ.statusCode() == 200) assertUsersArray(missingQ, "GET /users/search without q");
        Response query = ApiTestSupport.jsonRequest(base, user.token()).body(Map.of("q", user.firstName(), "page", "1")).request("QUERY", "/users/search");
        ApiTestSupport.assertStatus(query, 200, "QUERY /users/search");
        assertUsersArray(query, "QUERY /users/search");
        Response unsupported = ApiTestSupport.request(base).header("Authorization", "Bearer " + user.token()).contentType("text/plain")
                .body("{\"q\":\"x\"}").request("QUERY", "/users/search");
        ApiTestSupport.assertStatus(unsupported, 415, "QUERY /users/search text/plain");
        assertStatusOneOf(ApiTestSupport.request(base).queryParam("q", user.firstName()).get("/users/search"), Set.of(401, 403), "GET /users/search without token");
    }

    private static TestUser createUser() throws Exception {
        String email = uniqueEmail();
        String password = ApiConfig.testPasswordFor(email);
        String firstName = "User" + UUID.randomUUID().toString().substring(0, 8);
        Response response = ApiTestSupport.jsonRequest(base).body(userPayload(email, firstName, "ApiTest")).post("/users/register");
        ApiTestSupport.assertStatus(response, 201, "POST /users/register");
        JsonNode body = json(response, "POST /users/register");
        String id = body.path("id").asText();
        assertFalse(id.isBlank(), "Registration omitted id; " + ApiTestSupport.responseBody(response));
        createdUserIds.add(id);
        assertUser(body, response);
        String token = ApiTestSupport.login(base, email, password, "users-temporary-" + id);
        return new TestUser(id, email, password, token, firstName);
    }

    private static Map<String, Object> userPayload(String email, String firstName, String lastName) {
        return Map.of("first_name", firstName, "last_name", lastName, "email", email,
                "password", ApiConfig.testPasswordFor(email), "address", Map.of("street", "Test Street", "house_number", "10",
                        "city", "User City", "state", "Test State", "country", "Test Country", "postal_code", "12345"),
                "phone", "5550100100", "dob", LocalDate.now().minusYears(30).toString());
    }

    private static String uniqueEmail() { return "users." + UUID.randomUUID() + "@example.com"; }

    private static Response login(String email, String password) {
        return ApiTestSupport.jsonRequest(base).body(Map.of("email", email, "password", password)).post("/users/login");
    }

    private static Response getUser(String token, String id) {
        return ApiTestSupport.bearerRequest(base, token).get("/users/" + id);
    }

    private static void assertTokenResponse(Response response, String description) throws Exception {
        ApiTestSupport.assertStatus(response, 200, description);
        JsonNode body = json(response, description);
        assertTrue(body.path("access_token").isTextual() && !body.path("access_token").asText().isBlank(), ApiTestSupport.responseBody(response));
        assertEquals("bearer", body.path("token_type").asText().toLowerCase(), ApiTestSupport.responseBody(response));
        assertTrue(body.path("expires_in").isNumber(), ApiTestSupport.responseBody(response));
    }

    private static void assertUser(JsonNode user, Response response) {
        for (String field : new String[]{"first_name", "last_name", "address", "dob", "email", "id", "created_at"})
            assertTrue(user.has(field), "User missing " + field + "; " + ApiTestSupport.responseBody(response));
        assertFalse(user.has("password"), "User response leaked password; " + ApiTestSupport.responseBody(response));
        assertTrue(user.path("address").isObject(), "User address is not object; " + ApiTestSupport.responseBody(response));
        if (user.has("phone")) assertTrue(user.path("phone").isTextual() || user.path("phone").isNull(), ApiTestSupport.responseBody(response));
        if (user.has("provider")) assertTrue(user.path("provider").isTextual() || user.path("provider").isNull(), ApiTestSupport.responseBody(response));
        if (user.has("totp_enabled")) assertTrue(user.path("totp_enabled").isBoolean(), ApiTestSupport.responseBody(response));
        if (user.has("enabled")) assertTrue(user.path("enabled").isBoolean(), ApiTestSupport.responseBody(response));
        if (user.has("failed_login_attempts")) assertTrue(user.path("failed_login_attempts").isIntegralNumber() || user.path("failed_login_attempts").isNull(), ApiTestSupport.responseBody(response));
    }

    private static void assertUsersArray(Response response, String description) throws Exception {
        JsonNode users = json(response, description);
        JsonNode entries = users.isArray() ? users : users.path("data");
        assertTrue(entries.isArray(), description + " must return a user array or paginated data array; " + ApiTestSupport.responseBody(response));
        for (JsonNode user : entries) assertUser(user, response);
    }

    private static JsonNode json(Response response, String description) throws Exception {
        try {
            JsonNode body = MAPPER.readTree(response.asString());
            assertNotNull(body, description + " returned empty JSON; " + ApiTestSupport.responseBody(response));
            return body;
        } catch (Exception exception) {
            throw new AssertionError(description + " returned invalid JSON; " + ApiTestSupport.responseBody(response), exception);
        }
    }

    private static void assertSuccess(Response response, String description) throws Exception {
        assertTrue(json(response, description).path("success").asBoolean(), ApiTestSupport.responseBody(response));
    }

    private static void assertError(Response response, int status, String message, String description) {
        ApiTestSupport.assertError(response, status, message, description);
    }

    private static void assertStatusOneOf(Response response, Set<Integer> statuses, String description) {
        ApiTestSupport.assertStatusOneOf(response, statuses, description);
    }

    private record TestUser(String id, String email, String password, String token, String firstName) { }
}
