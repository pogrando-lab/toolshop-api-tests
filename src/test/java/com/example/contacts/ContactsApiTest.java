package com.example.contacts;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.support.ApiTestSupport;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContactsApiTest {
    private static final String DEFAULT_ADMIN_EMAIL = "admin@practicesoftwaretesting.com";
    private static final String DEFAULT_ADMIN_PASSWORD = "welcome01";
    private static final String DEFAULT_USER_EMAIL = "customer@practicesoftwaretesting.com";
    private static final String DEFAULT_USER_PASSWORD = "welcome01";
    private static final String ATTACH_FILE_ROUTE = "/messages/{messageId}/attach-file";
    private static final String REPLY_ROUTE = "/messages/{messageId}/reply";
    private static final String STATUS_ROUTE = "/messages/{messageId}/status";
    private static final String INVALID_TOKEN = "invalid-token";
    private static final String PERSISTENT_WRITES_PROPERTY = "contacts.allowPersistentWrites";
    private static final String PERSISTENT_WRITES_ENV = "CONTACTS_ALLOW_PERSISTENT_WRITES";

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private static RequestSpecification baseRequest;
    private static String adminToken;
    private static String userToken;
    private static String sharedTestMessageId;

    @BeforeAll
    static void setUp() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "contacts");
        baseRequest = ApiTestSupport.baseRequest().accept(ContentType.JSON);

        adminToken = login(
                ApiTestSupport.accountSetting("contacts", "admin", "email", DEFAULT_ADMIN_EMAIL),
                ApiTestSupport.accountSetting("contacts", "admin", "password", DEFAULT_ADMIN_PASSWORD),
                "admin");
        String userEmail = ApiTestSupport.accountSetting("contacts", "user", "email", DEFAULT_USER_EMAIL);
        userToken = login(userEmail,
                ApiTestSupport.accountPassword("contacts", "user", userEmail, DEFAULT_USER_PASSWORD),
                "user");
    }

    @Test
    void adminGetsPaginatedMessages() {
        getMessagePage(adminToken, 1);
    }

    @Test
    void userGetsOnlyMessagesIncludedInAdminCollection() {
        List<String> responseBodies = new ArrayList<>();
        List<ContactMessageResponse> adminMessages = getAllMessages(adminToken, responseBodies);
        List<ContactMessageResponse> userMessages = getAllMessages(userToken, responseBodies);
        List<String> adminIds = adminMessages.stream().map(ContactMessageResponse::id).toList();
        List<String> userIds = userMessages.stream().map(ContactMessageResponse::id).toList();

        assertTrue(adminIds.containsAll(userIds),
                "User messages must be a subset of the admin collection; HTTP 200; response bodies="
                        + responseBodies);
    }

    @Test
    void userCanReadMessageFromTheirCollection() {
        List<ContactMessageResponse> messages = getAllMessages(userToken);
        ContactMessageResponse fixture = messages.stream()
                .filter(message -> message.id() != null && !message.id().isBlank())
                .findFirst()
                .orElse(null);
        Assumptions.assumeTrue(fixture != null,
                "No user-owned message is available as a read-only fixture");

        Response response = getMessageResponse(userToken, fixture.id());
        assertStatus(response, 200, "GET /messages/{messageId} as user");
        ContactMessageResponse message = response.as(ContactMessageResponse.class);
        assertEquals(fixture.id(), message.id(),
                "User received a different message; " + responseBody(response));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void listingMessagesWithoutValidTokenReturns401(String tokenMode) {
        RequestSpecification request = tokenMode.equals("missing")
                ? baseRequest
                : bearerRequest(INVALID_TOKEN);
        Response response = given()
                .spec(request)
                .queryParam("page", 1)
                .get("/messages")
                .then()
                .extract()
                .response();

        assertError(response, 401, "Unauthorized",
                "GET /messages with " + tokenMode + " token");
    }

    @Test
    void messagesUnknownRouteReturns404() {
        Response response = given()
                .spec(baseRequest)
                .get("/messages/not-a-message/extra")
                .then()
                .extract()
                .response();

        assertError(response, 404, "Resource not found",
                "GET /messages/not-a-message/extra");
    }

    @Test
    void messagesUnsupportedMethodReturns405() {
        requirePersistentWritesEnabled("PATCH /messages method-not-allowed probe");
        Response response = given()
                .spec(baseRequest)
                .patch("/messages")
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "PATCH /messages");
    }

    @Test
    void newContactMessageCanBeSentWithoutToken() {
        requirePersistentWritesEnabled("POST /messages");
        Response response = jsonRequest()
                .body(uniqueContactRequest("new-contact"))
                .post("/messages")
                .then()
                .extract()
                .response();

        assertStatus(response, 200, "POST /messages without a token");
        assertSuccess(response, "POST /messages without a token");
    }

    @Test
    void newContactMessageWithInvalidEmailReturns422() {
        requirePersistentWritesEnabled("POST /messages with invalid email");
        Response response = jsonRequest()
                .body(new ContactRequest("API Test", "not-an-email", uniqueSubject("invalid-email"),
                        "Contact message with an invalid email"))
                .post("/messages")
                .then()
                .extract()
                .response();

        assertStatus(response, 422, "POST /messages with an invalid email");
    }

    @Test
    void newContactMessageWithEmptyRequiredFieldsReturns422() {
        requirePersistentWritesEnabled("POST /messages with empty fields");
        Response response = jsonRequest()
                .body("{\"name\":\"\",\"email\":\"\",\"subject\":\"\",\"message\":\"\"}")
                .post("/messages")
                .then()
                .extract()
                .response();

        assertStatus(response, 422, "POST /messages with empty required fields");
    }

    @Test
    void newContactMessageExceedingMessageLengthReturns422() {
        requirePersistentWritesEnabled("POST /messages with a message over 250 characters");
        ContactRequest request = new ContactRequest(
                "API Test",
                "contacts-test@example.com",
                uniqueSubject("message-too-long"),
                "x".repeat(251));
        Response response = jsonRequest()
                .body(request)
                .post("/messages")
                .then()
                .extract()
                .response();

        assertStatus(response, 422, "POST /messages with message longer than Swagger maxLength 250");
    }

    @Test
    void newContactMessageWithMalformedJsonReturns422() {
        requirePersistentWritesEnabled("POST /messages with malformed JSON");
        Response response = jsonRequest()
                .body("{")
                .post("/messages")
                .then()
                .extract()
                .response();

        assertStatus(response, 422, "POST /messages with malformed JSON");
    }

    @Test
    void newContactMessageWithUnsupportedContentTypeReturns415() {
        requirePersistentWritesEnabled("POST /messages with text/plain");
        Response response = given()
                .spec(baseRequest)
                .contentType("text/plain")
                .body("not-json")
                .post("/messages")
                .then()
                .extract()
                .response();

        assertStatus(response, 415, "POST /messages with text/plain");
    }

    @Test
    void newContactMessageUnknownRouteReturns404() {
        requirePersistentWritesEnabled("POST /messages at an unknown route");
        Response response = jsonRequest()
                .body("{")
                .post("/messages/not-a-message/extra")
                .then()
                .extract()
                .response();

        assertError(response, 404, "Resource not found",
                "POST /messages/not-a-message/extra");
    }

    @Test
    void newContactMessageUnsupportedMethodReturns405() {
        requirePersistentWritesEnabled("PUT /messages");
        Response response = jsonRequest()
                .body("{")
                .put("/messages")
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "PUT /messages");
    }

    @Test
    void attachmentCanBeUploadedWithoutToken() {
        requirePersistentWritesEnabled("POST " + ATTACH_FILE_ROUTE);
        Response response = uploadFile(baseRequest, testMessageId(), "contact.txt");
        assertStatus(response, 200, "POST " + ATTACH_FILE_ROUTE + " without a token");
        assertSuccess(response, "POST " + ATTACH_FILE_ROUTE + " without a token");
    }

    @Test
    void attachmentRouteDoesNotRequireAValidToken() {
        requirePersistentWritesEnabled("POST " + ATTACH_FILE_ROUTE + " with an invalid token");
        Response response = uploadFile(bearerRequest(INVALID_TOKEN), testMessageId(), "contact-invalid-token.txt");
        assertStatus(response, 200, "POST " + ATTACH_FILE_ROUTE + " with an invalid token");
        assertSuccess(response, "POST " + ATTACH_FILE_ROUTE + " with an invalid token");
    }

    @Test
    void attachmentToUnknownMessageReturns404() {
        requirePersistentWritesEnabled("POST " + ATTACH_FILE_ROUTE + " with an unknown id");
        Response response = uploadFile(baseRequest, unknownId(), "missing-message.txt");
        assertError(response, 404, "Resource not found",
                "POST " + ATTACH_FILE_ROUTE + " with an unknown id");
    }

    @Test
    void attachmentWithoutFileReturns422() {
        requirePersistentWritesEnabled("POST " + ATTACH_FILE_ROUTE + " without a file");
        Response response = given()
                .spec(baseRequest)
                .pathParam("messageId", testMessageId())
                .post(ATTACH_FILE_ROUTE)
                .then()
                .extract()
                .response();

        assertStatus(response, 422, "POST " + ATTACH_FILE_ROUTE + " without a file");
    }

    @Test
    void emptyAttachmentReturns422() {
        requirePersistentWritesEnabled("POST " + ATTACH_FILE_ROUTE + " with an empty file");
        Response response = given()
                .spec(baseRequest)
                .pathParam("messageId", testMessageId())
                .multiPart("file", "empty.txt", new byte[0], "text/plain")
                .post(ATTACH_FILE_ROUTE)
                .then()
                .extract()
                .response();

        assertStatus(response, 422, "POST " + ATTACH_FILE_ROUTE + " with an empty file");
    }

    @Test
    void attachmentUnsupportedMethodReturns405() {
        requirePersistentWritesEnabled("PUT " + ATTACH_FILE_ROUTE);
        Response response = given()
                .spec(baseRequest)
                .pathParam("messageId", testMessageId())
                .put(ATTACH_FILE_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "PUT " + ATTACH_FILE_ROUTE);
    }

    @Test
    void getMessageByIdReturnsMessageFields() {
        Response response = given()
                .spec(bearerRequest(adminToken))
                .pathParam("messageId", testMessageId())
                .get("/messages/{messageId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /messages/{messageId} as admin");

        ContactMessageResponse message = response.as(ContactMessageResponse.class);
        assertNotNull(message, "GET /messages/{messageId} returned no object; " + responseBody(response));
        assertAll("GET /messages/{messageId} response",
                () -> assertNotNull(message.id(), responseBody(response)),
                () -> assertFalse(message.id().isBlank(), responseBody(response)),
                () -> assertNotNull(message.subject(), responseBody(response)),
                () -> assertNotNull(message.message(), responseBody(response)),
                () -> assertNotNull(message.status(), responseBody(response)),
                () -> assertNotNull(message.createdAt(), responseBody(response)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void getMessageWithoutValidTokenReturns401(String tokenMode) {
        RequestSpecification request = tokenMode.equals("missing")
                ? baseRequest
                : bearerRequest(INVALID_TOKEN);
        Response response = given()
                .spec(request)
                .pathParam("messageId", testMessageId())
                .get("/messages/{messageId}")
                .then()
                .extract()
                .response();

        assertError(response, 401, "Unauthorized",
                "GET /messages/{messageId} with " + tokenMode + " token");
    }

    @Test
    void getUnknownMessageReturns404() {
        Response response = given()
                .spec(bearerRequest(adminToken))
                .pathParam("messageId", unknownId())
                .get("/messages/{messageId}")
                .then()
                .extract()
                .response();

        assertError(response, 404, "Requested item not found",
                "GET /messages/{messageId} with an unknown id");
    }

    @Test
    void getMessageUnsupportedMethodReturns405() {
        requirePersistentWritesEnabled("POST /messages/{messageId} method-not-allowed probe");
        Response response = given()
                .spec(bearerRequest(adminToken))
                .pathParam("messageId", testMessageId())
                .post("/messages/{messageId}")
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "POST /messages/{messageId}");
    }

    @Test
    void replyReturnsMessageAndUserDetails() {
        requirePersistentWritesEnabled("POST " + REPLY_ROUTE);
        ContactRequest reply = uniqueContactRequest("reply");
        Response response = jsonRequest()
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", testMessageId())
                .body(reply)
                .post(REPLY_ROUTE)
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "POST " + REPLY_ROUTE);

        ContactReplyResponse result = response.as(ContactReplyResponse.class);
        assertNotNull(result, "POST " + REPLY_ROUTE + " returned no object; " + responseBody(response));
        assertNotNull(result.user(), "Reply response did not contain user; " + responseBody(response));
        assertNotNull(result.user().address(),
                "Reply response user did not contain address; " + responseBody(response));
        assertAll("POST " + REPLY_ROUTE + " response",
                () -> assertEquals(reply.message(), result.message(), responseBody(response)),
                () -> assertNotNull(result.id(), responseBody(response)),
                () -> assertNotNull(result.createdAt(), responseBody(response)),
                () -> assertNotNull(result.user().firstName(), responseBody(response)),
                () -> assertNotNull(result.user().lastName(), responseBody(response)),
                () -> assertNotNull(result.user().email(), responseBody(response)),
                () -> assertNotNull(result.user().id(), responseBody(response)));
    }

    @Test
    void replyWithUnsupportedContentTypeReturns415() {
        requirePersistentWritesEnabled("POST " + REPLY_ROUTE + " with text/plain");
        Response response = given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", testMessageId())
                .contentType("text/plain")
                .body("not-json")
                .post(REPLY_ROUTE)
                .then()
                .extract()
                .response();

        assertStatus(response, 415, "POST " + REPLY_ROUTE + " with text/plain");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void replyWithoutValidTokenReturns401(String tokenMode) {
        requirePersistentWritesEnabled("POST " + REPLY_ROUTE + " with " + tokenMode + " token");
        RequestSpecification request = tokenMode.equals("missing")
                ? jsonRequest()
                : jsonRequest().header("Authorization", "Bearer " + INVALID_TOKEN);
        Response response = given()
                .spec(request)
                .pathParam("messageId", testMessageId())
                .body(uniqueContactRequest("unauthorized-reply"))
                .post(REPLY_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 401, "Unauthorized",
                "POST " + REPLY_ROUTE + " with " + tokenMode + " token");
    }

    @Test
    void replyToUnknownMessageReturns404() {
        requirePersistentWritesEnabled("POST " + REPLY_ROUTE + " with an unknown id");
        Response response = jsonRequest()
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", unknownId())
                .body(uniqueContactRequest("reply-not-found"))
                .post(REPLY_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 404, "Requested item not found",
                "POST " + REPLY_ROUTE + " with an unknown id");
    }

    @Test
    void replyUnsupportedMethodReturns405() {
        requirePersistentWritesEnabled("PUT " + REPLY_ROUTE);
        Response response = jsonRequest()
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", testMessageId())
                .body(uniqueContactRequest("reply-unsupported"))
                .put(REPLY_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "PUT " + REPLY_ROUTE);
    }

    @Test
    void statusCanBeUpdatedAndReadBack() {
        String messageId = testMessageId();
        ContactMessageStatus originalStatus = currentMessageStatus(messageId);

        try {
            for (ContactMessageStatus status : ContactMessageStatus.values()) {
                Response update = jsonRequest()
                        .header("Authorization", "Bearer " + adminToken)
                        .pathParam("messageId", messageId)
                        .body(new ContactStatusRequest(status))
                        .put(STATUS_ROUTE)
                        .then()
                        .extract()
                        .response();
                assertStatus(update, 200, "PUT " + STATUS_ROUTE + " with status " + status);
                assertSuccess(update, "PUT " + STATUS_ROUTE + " with status " + status);

                Response updatedResponse = getMessageResponse(adminToken, messageId);
                assertStatus(updatedResponse, 200,
                        "GET /messages/{messageId} after setting status " + status);
                ContactMessageResponse updatedMessage = updatedResponse.as(ContactMessageResponse.class);
                assertEquals(status.name(), updatedMessage.status(),
                        "Status was not persisted; HTTP " + updatedResponse.statusCode()
                                + "; " + responseBody(updatedResponse));
            }
        } finally {
            restoreMessageStatus(messageId, originalStatus);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void statusUpdateWithoutValidTokenReturns401(String tokenMode) {
        String messageId = testMessageId();
        RequestSpecification request = tokenMode.equals("missing")
                ? jsonRequest()
                : jsonRequest().header("Authorization", "Bearer " + INVALID_TOKEN);
        Response response = withOriginalStatusRestored(messageId, () -> given()
                .spec(request)
                .pathParam("messageId", messageId)
                .body(new ContactStatusRequest(ContactMessageStatus.RESOLVED))
                .put(STATUS_ROUTE)
                .then()
                .extract()
                .response());

        assertError(response, 401, "Unauthorized",
                "PUT " + STATUS_ROUTE + " with " + tokenMode + " token");
    }

    @Test
    void statusUpdateForUnknownMessageReturns404() {
        requirePersistentWritesEnabled("PUT " + STATUS_ROUTE + " with an unknown id");
        Response response = jsonRequest()
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", unknownId())
                .body(new ContactStatusRequest(ContactMessageStatus.RESOLVED))
                .put(STATUS_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 404, "Requested item not found",
                "PUT " + STATUS_ROUTE + " with an unknown id");
    }

    @Test
    void statusUpdateWithUnsupportedMethodReturns405() {
        String messageId = testMessageId();
        Response response = withOriginalStatusRestored(messageId, () -> jsonRequest()
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", messageId)
                .body(new ContactStatusRequest(ContactMessageStatus.RESOLVED))
                .patch(STATUS_ROUTE)
                .then()
                .extract()
                .response());

        assertError(response, 405, "Method is not allowed for the requested route",
                "PATCH " + STATUS_ROUTE);
    }

    @Test
    void statusWithUnsupportedContentTypeReturns415() {
        String messageId = testMessageId();
        Response response = withOriginalStatusRestored(messageId, () -> given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", messageId)
                .contentType("text/plain")
                .body("not-json")
                .put(STATUS_ROUTE)
                .then()
                .extract()
                .response());

        assertStatus(response, 415, "PUT " + STATUS_ROUTE + " with text/plain");
    }

    @Test
    void statusUpdateWithInvalidValueReturns422() {
        String messageId = testMessageId();
        Response response = withOriginalStatusRestored(messageId, () -> jsonRequest()
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", messageId)
                .body("{\"status\":\"NOT_A_STATUS\"}")
                .put(STATUS_ROUTE)
                .then()
                .extract()
                .response());

        assertStatus(response, 422, "PUT " + STATUS_ROUTE + " with an invalid status");
    }

    @Test
    void statusUpdateWithMalformedJsonReturns422() {
        String messageId = testMessageId();
        Response response = withOriginalStatusRestored(messageId, () -> jsonRequest()
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", messageId)
                .body("{")
                .put(STATUS_ROUTE)
                .then()
                .extract()
                .response());

        assertStatus(response, 422, "PUT " + STATUS_ROUTE + " with malformed JSON");
    }

    private static ContactMessagePageResponse getMessagePage(String token, int page) {
        return getMessagePage(token, page, null);
    }

    private static ContactMessagePageResponse getMessagePage(
            String token,
            int page,
            List<String> responseBodies
    ) {
        Response response = given()
                .spec(bearerRequest(token))
                .queryParam("page", page)
                .get("/messages")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /messages?page=" + page);
        if (responseBodies != null) {
            responseBodies.add(response.asString());
        }

        ContactMessagePageResponse result = response.as(ContactMessagePageResponse.class);
        assertPageShape(result, responseBody(response));
        return result;
    }

    private static List<ContactMessageResponse> getAllMessages(String token) {
        return getAllMessages(token, null);
    }

    private static List<ContactMessageResponse> getAllMessages(String token, List<String> responseBodies) {
        ContactMessagePageResponse firstPage = getMessagePage(token, 1, responseBodies);
        List<ContactMessageResponse> messages = new ArrayList<>(firstPage.data());
        for (int page = 2; page <= firstPage.lastPage(); page++) {
            messages.addAll(getMessagePage(token, page, responseBodies).data());
        }
        return messages;
    }

    private static Response getMessageResponse(String token, String messageId) {
        return given()
                .spec(bearerRequest(token))
                .pathParam("messageId", messageId)
                .get("/messages/{messageId}")
                .then()
                .extract()
                .response();
    }

    private static ContactMessageStatus currentMessageStatus(String messageId) {
        Response response = getMessageResponse(adminToken, messageId);
        assertStatus(response, 200, "GET /messages/{messageId} before status update");
        String statusValue = response.as(ContactMessageResponse.class).status();
        return Arrays.stream(ContactMessageStatus.values())
                .filter(status -> status.name().equals(statusValue))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "Unexpected message status " + statusValue + "; " + responseBody(response)));
    }

    private static Response withOriginalStatusRestored(String messageId, Supplier<Response> request) {
        ContactMessageStatus originalStatus = currentMessageStatus(messageId);
        try {
            return request.get();
        } finally {
            restoreMessageStatus(messageId, originalStatus);
        }
    }

    private static void restoreMessageStatus(String messageId, ContactMessageStatus status) {
        Response response = jsonRequest()
                .header("Authorization", "Bearer " + adminToken)
                .pathParam("messageId", messageId)
                .body(new ContactStatusRequest(status))
                .put(STATUS_ROUTE)
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "Restoring message status with PUT " + STATUS_ROUTE);
        assertSuccess(response, "Restoring message status with PUT " + STATUS_ROUTE);

        Response restoredMessage = getMessageResponse(adminToken, messageId);
        assertStatus(restoredMessage, 200, "GET /messages/{messageId} after status restoration");
        assertEquals(status.name(), restoredMessage.as(ContactMessageResponse.class).status(),
                "Message status was not restored; " + responseBody(restoredMessage));
    }

    private static String testMessageId() {
        synchronized (ContactsApiTest.class) {
            if (sharedTestMessageId != null) {
                return sharedTestMessageId;
            }

            ContactMessageResponse existingMessage = getAllMessages(adminToken).stream()
                    .filter(message -> message.id() != null && !message.id().isBlank())
                    .findFirst()
                    .orElse(null);
            Assumptions.assumeTrue(existingMessage != null,
                    "No existing message is available as a fixture; Swagger v5 has no DELETE /messages route");
            sharedTestMessageId = existingMessage.id();
            return sharedTestMessageId;
        }
    }

    private static Response uploadFile(RequestSpecification request, String messageId, String fileName) {
        return given()
                .spec(request)
                .pathParam("messageId", messageId)
                .multiPart("file", fileName, "contact attachment".getBytes(), "text/plain")
                .post(ATTACH_FILE_ROUTE)
                .then()
                .extract()
                .response();
    }

    private static ContactRequest uniqueContactRequest(String label) {
        String marker = uniqueSubject(label);
        return new ContactRequest(
                "API Test",
                "contacts-test@example.com",
                marker,
                "Automated Contacts API test message " + marker);
    }

    private static String uniqueSubject(String label) {
        return "api-test-" + label + "-" + UUID.randomUUID();
    }

    private static RequestSpecification jsonRequest() {
        return given().spec(baseRequest).contentType(ContentType.JSON);
    }

    private static void requirePersistentWritesEnabled(String operation) {
        String enabled = ApiTestSupport.setting(
                PERSISTENT_WRITES_PROPERTY,
                PERSISTENT_WRITES_ENV,
                "false");
        Assumptions.assumeTrue(Boolean.parseBoolean(enabled),
                operation + " can leave data because Swagger v5 has no message-delete operation. "
                        + "Set -D" + PERSISTENT_WRITES_PROPERTY + "=true to run it.");
    }

    private static RequestSpecification bearerRequest(String token) {
        return given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + token);
    }

    private static String login(String email, String password, String role) {
        Response response = jsonRequest()
                .body(new ContactLoginRequest(email, password))
                .post("/users/login")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "Logging in as configured " + role);

        ContactLoginResponse result = response.as(ContactLoginResponse.class);
        assertNotNull(result.accessToken(),
                "Login response for " + role + " did not contain access_token; " + responseBody(response));
        assertFalse(result.accessToken().isBlank(),
                "Login response for " + role + " returned an empty access_token; " + responseBody(response));
        return result.accessToken();
    }

    private static void assertPageShape(ContactMessagePageResponse page, String body) {
        assertNotNull(page, "GET /messages returned no pagination object; " + body);
        assertNotNull(page.data(), "GET /messages did not contain data; " + body);
        assertNotNull(page.currentPage(), "GET /messages did not contain current_page; " + body);
        assertNotNull(page.lastPage(), "GET /messages did not contain last_page; " + body);
        assertNotNull(page.perPage(), "GET /messages did not contain per_page; " + body);
        assertNotNull(page.total(), "GET /messages did not contain total; " + body);
    }

    private static void assertSuccess(Response response, String description) {
        ContactMutationResponse body = response.as(ContactMutationResponse.class);
        assertNotNull(body, description + " returned no response object; " + responseBody(response));
        assertEquals(Boolean.TRUE, body.success(),
                description + " expected success=true; HTTP " + response.statusCode()
                        + "; " + responseBody(response));
    }

    private static void assertError(Response response, int status, String message, String description) {
        assertStatus(response, status, description);
        ContactErrorResponse error = response.as(ContactErrorResponse.class);
        assertNotNull(error, description + " returned no error object; " + responseBody(response));
        assertEquals(message, error.message(),
                description + " returned an unexpected message; " + responseBody(response));
    }

    private static void assertStatus(Response response, int expectedStatus, String description) {
        assertEquals(expectedStatus, response.statusCode(),
                description + " expected HTTP " + expectedStatus + " but got "
                        + response.statusCode() + "; " + responseBody(response));
    }

    private static String responseBody(Response response) {
        return "HTTP " + response.statusCode() + "; response body: " + response.asString();
    }

    private static String unknownId() {
        return "missing-" + UUID.randomUUID();
    }

}
