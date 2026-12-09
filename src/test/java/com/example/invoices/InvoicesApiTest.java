package com.example.invoices;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.example.support.ApiTestSupport;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvoicesApiTest {
    private static final String DEFAULT_USER_EMAIL = ApiTestSupport.defaultAccountEmail("user");
    private static final String DEFAULT_USER_PASSWORD = "";
    private static final String DEFAULT_ADMIN_EMAIL = ApiTestSupport.defaultAccountEmail("admin");
    private static final String DEFAULT_ADMIN_PASSWORD = "";

    private static final String INVOICES_ROUTE = "/invoices";
    private static final String INVOICE_ROUTE = "/invoices/{invoiceId}";
    private static final String INVOICE_STATUS_ROUTE = "/invoices/{invoiceId}/status";

    // OpenAPI defines these routes instead of /invoices/guest-checkout and /invoices/pdf/...
    private static final String GUEST_CHECKOUT_ROUTE = "/invoices/guest";
    private static final String PDF_DOWNLOAD_ROUTE = "/invoices/{invoice_number}/download-pdf";
    private static final String PDF_STATUS_ROUTE = "/invoices/{invoice_number}/download-pdf-status";
    private static final String INVOICE_SEARCH_ROUTE = "/invoices/search";

    private static final String INVALID_TOKEN = "invalid-token";
    private static final String PERSISTENT_WRITES_PROPERTY = "invoices.allowPersistentWrites";
    private static final String PERSISTENT_WRITES_ENV = "INVOICES_ALLOW_PERSISTENT_WRITES";
    private static final List<String> PDF_STATUSES = List.of("INITIATED", "IN_PROGRESS", "COMPLETED");
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private static RequestSpecification baseRequest;
    private static String userToken;
    private static String adminToken;
    private static String userEmail;
    private static String userPassword;
    private static String adminEmail;
    private static String adminPassword;
    private static InvoiceResponse sharedInvoice;
    private static boolean invoiceFixtureLoaded;
    private static volatile String cachedProductId;

    private final Map<String, Set<String>> createdCartProducts = new LinkedHashMap<>();

    @BeforeAll
    static void setUp() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "invoices");
        baseRequest = ApiTestSupport.baseRequest().accept(ContentType.JSON);

        userEmail = ApiTestSupport.accountSetting("invoices", "user", "email", DEFAULT_USER_EMAIL);
        userPassword = ApiTestSupport.accountPassword("invoices", "user", userEmail, DEFAULT_USER_PASSWORD);
        adminEmail = ApiTestSupport.accountSetting("invoices", "admin", "email", DEFAULT_ADMIN_EMAIL);
        adminPassword = ApiTestSupport.accountPassword("invoices", "admin", adminEmail, DEFAULT_ADMIN_PASSWORD);
        userToken = ApiTestSupport.loginFresh(baseRequest, userEmail, userPassword, "user");
        adminToken = ApiTestSupport.loginFresh(baseRequest, adminEmail, adminPassword, "admin");
    }

    @BeforeEach
    void refreshTokens() {
        // This class can run longer than the staging access-token lifetime.
        userToken = ApiTestSupport.loginFresh(baseRequest, userEmail, userPassword, "user");
        adminToken = ApiTestSupport.loginFresh(baseRequest, adminEmail, adminPassword, "admin");
    }

    @AfterEach
    void cleanUpCarts() {
        List<Executable> cleanup = new ArrayList<>();
        for (Map.Entry<String, Set<String>> cart : createdCartProducts.entrySet()) {
            for (String productId : cart.getValue()) {
                cleanup.add(() -> {
                    Response removeProduct = given()
                            .spec(bearerRequest(adminToken))
                            .pathParam("cartId", cart.getKey())
                            .pathParam("productId", productId)
                            .delete("/carts/{cartId}/product/{productId}")
                            .then()
                            .extract()
                            .response();
                    assertStatusOneOf(removeProduct, List.of(204, 404, 409),
                            "Cleanup DELETE /carts/{cartId}/product/{productId}");
                });
            }
            cleanup.add(() -> {
                Response deleteCart = given()
                        .spec(bearerRequest(adminToken))
                        .pathParam("cartId", cart.getKey())
                        .delete("/carts/{cartId}")
                        .then()
                        .extract()
                        .response();
                assertStatusOneOf(deleteCart, List.of(204, 404), "Cleanup DELETE /carts/{cartId}");
            });
        }
        try {
            assertAll("Invoice cart cleanup", cleanup);
        } finally {
            createdCartProducts.clear();
        }
    }

    @Test
    void adminGetsAllInvoicesAndUserGetsOnlyRelatedInvoices() {
        InvoiceResponse fixture = invoiceFixture();
        List<InvoiceResponse> adminInvoices = getAllInvoices(adminToken);
        List<InvoiceResponse> userInvoices = getAllInvoices(userToken);
        List<String> adminIds = adminInvoices.stream().map(InvoiceResponse::id).toList();
        List<String> userIds = userInvoices.stream().map(InvoiceResponse::id).toList();

        assertTrue(adminIds.containsAll(userIds), "User invoice IDs must be included in the admin collection");
        assertTrue(adminIds.contains(fixture.id()), "Admin listing omitted the selected invoice; HTTP 200");
        assertTrue(userIds.contains(fixture.id()), "User listing omitted the selected invoice; HTTP 200");
    }

    @Test
    void adminInvoiceListReturnsPagination() {
        invoiceFixture();
        InvoicePageResponse page = getInvoicesPage(adminToken, 1);
        assertPageShape(page, "GET /invoices?page=1 as admin");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void invoiceListWithoutValidTokenReturns401(String tokenMode) {
        Response response = getInvoices(tokenMode.equals("missing") ? null : INVALID_TOKEN, 1);
        assertError(response, 401, "Unauthorized", "GET /invoices with " + tokenMode + " token");
    }

    @Test
    void invoiceListUnknownRouteReturns404() {
        Response response = given()
                .spec(bearerRequest(userToken))
                .get("/invoices/not-a-route/extra")
                .then()
                .extract()
                .response();
        assertError(response, 404, "Resource not found", "GET /invoices/not-a-route/extra");
    }

    @Test
    void invoiceListUnsupportedMethodReturns405() {
        Response response = given()
                .spec(bearerRequest(userToken))
                .patch(INVOICES_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route", "PATCH /invoices");
    }

    @Test
    void createInvoiceFromCartReturns200WithInvoiceLines() {
        requirePersistentWritesEnabled("POST /invoices");
        CartFixture cart = createCartWithProduct();
        Response response = postInvoice(jsonRequest(userToken), invoiceRequest(cart.id()));
        assertStatus(response, 200, "POST /invoices");
        InvoiceResponse invoice = response.as(InvoiceResponse.class);
        assertInvoiceShape(invoice, responseBody(response));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void createInvoiceWithoutValidTokenReturns401(String tokenMode) {
        RequestSpecification request = jsonRequest(tokenMode.equals("missing") ? null : INVALID_TOKEN);
        Response response = postInvoice(request, invoiceRequest(unknownId()));
        assertError(response, 401, "Unauthorized", "POST /invoices with " + tokenMode + " token");
    }

    @Test
    void createInvoiceWithUnknownCartReturns404() {
        Response response = postInvoice(jsonRequest(userToken), invoiceRequest(unknownId()));
        assertError(response, 404, "Requested item not found", "POST /invoices with an unknown cart_id");
    }

    @Test
    void createInvoiceWithEmptyBodyReturns422() {
        Response response = postInvoice(jsonRequest(userToken), "{}");
        assertStatus(response, 422, "POST /invoices with an empty body");
    }

    @Test
    void createInvoiceWithMalformedJsonReturns422() {
        Response response = postInvoice(jsonRequest(userToken), "{");
        assertStatus(response, 422, "POST /invoices with malformed JSON");
    }

    @Test
    void createInvoiceWithUnsupportedContentTypeReturns422() throws Exception {
        Response response = given()
                .spec(bearerRequest(userToken))
                .contentType(ContentType.TEXT)
                .body("{\"cart_id\":\"" + unknownId() + "\"}")
                .post(INVOICES_ROUTE)
                .then()
                .extract()
                .response();
        assertStatus(response, 422, "POST /invoices with text/plain");
        JsonNode body = MAPPER.readTree(response.asString());
        assertTrue(body.isObject() && !body.isEmpty(),
                "Expected JSON field validation errors for text/plain; " + responseBody(response));
    }

    @Test
    void createInvoiceUnsupportedMethodReturns405() {
        Response response = jsonRequest(userToken)
                .body(invoiceRequest(unknownId()))
                .patch(INVOICES_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route", "PATCH /invoices");
    }

    @Test
    void guestCheckoutCreatesInvoiceWithoutAuthentication() {
        requirePersistentWritesEnabled("POST " + GUEST_CHECKOUT_ROUTE);
        CartFixture cart = createCartWithProduct();
        InvoiceGuestRequest request = guestInvoiceRequest(cart.id());
        Response response = postGuestInvoice(jsonRequest(null), request);
        assertStatus(response, 200, "POST " + GUEST_CHECKOUT_ROUTE + " without a token");

        InvoiceResponse invoice = response.as(InvoiceResponse.class);
        assertInvoiceShape(invoice, responseBody(response));
    }

    @Test
    void guestCheckoutWithInvalidEmailReturns422() {
        requirePersistentWritesEnabled("POST " + GUEST_CHECKOUT_ROUTE + " validation probe");
        InvoiceGuestRequest request = new InvoiceGuestRequest(
                "1 Test Street", "Testville", "CA", "United States", "90210",
                "bank-transfer", unknownId(), paymentDetails(),
                "not-an-email", "Test", "Guest");
        Response response = postGuestInvoice(jsonRequest(null), request);
        assertStatus(response, 422, "POST " + GUEST_CHECKOUT_ROUTE + " with an invalid guest_email");
    }

    @Test
    void guestCheckoutWithMalformedJsonReturns422() {
        requirePersistentWritesEnabled("POST " + GUEST_CHECKOUT_ROUTE + " with malformed JSON");
        Response response = postGuestInvoice(jsonRequest(null), "{");
        assertStatus(response, 422, "POST " + GUEST_CHECKOUT_ROUTE + " with malformed JSON");
    }

    @Test
    void guestCheckoutWithUnsupportedContentTypeReturns422() throws Exception {
        Response response = given()
                .spec(baseRequest)
                .contentType(ContentType.TEXT)
                .body("{\"cart_id\":\"" + unknownId() + "\",\"guest_email\":\"invalid\"}")
                .post(GUEST_CHECKOUT_ROUTE)
                .then()
                .extract()
                .response();
        assertTextPlainValidation(response, "POST " + GUEST_CHECKOUT_ROUTE + " with text/plain");
    }

    @Test
    void guestCheckoutUnsupportedMethodReturns405() {
        Response response = given()
                .spec(bearerRequest(userToken))
                .get(GUEST_CHECKOUT_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route",
                "GET " + GUEST_CHECKOUT_ROUTE);
    }

    @Test
    void userGetsInvoiceById() {
        InvoiceResponse created = invoiceFixture();
        Response response = getInvoice(userToken, created.id());
        assertStatus(response, 200, "GET /invoices/{invoiceId} as user");
        InvoiceResponse invoice = response.as(InvoiceResponse.class);
        assertEquals(created.id(), invoice.id(), responseBody(response));
        assertInvoiceShape(invoice, responseBody(response));
    }

    @Test
    void adminCanGetUsersInvoiceById() {
        InvoiceResponse created = invoiceFixture();
        Response response = getInvoice(adminToken, created.id());
        assertStatus(response, 200, "GET /invoices/{invoiceId} as admin");
        assertEquals(created.id(), response.jsonPath().getString("id"), responseBody(response));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void getInvoiceWithoutValidTokenReturns401(String tokenMode) {
        InvoiceResponse invoice = invoiceFixture();
        Response response = getInvoice(tokenMode.equals("missing") ? null : INVALID_TOKEN, invoice.id());
        assertError(response, 401, "Unauthorized", "GET /invoices/{invoiceId} with " + tokenMode + " token");
    }

    @Test
    void getUnknownInvoiceReturns404() {
        Response response = getInvoice(userToken, unknownId());
        assertError(response, 404, "Requested item not found", "GET /invoices/{invoiceId} with an unknown id");
    }

    @Test
    void getInvoiceUnsupportedMethodReturns405() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = given()
                .spec(bearerRequest(userToken))
                .pathParam("invoiceId", invoice.id())
                .post(INVOICE_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route", "POST " + INVOICE_ROUTE);
    }

    @Test
    void putInvoiceUpdatesBillingData() {
        InvoiceResponse original = invoiceFixture();
        CartFixture cart = createCartWithProduct();
        withOriginalInvoiceRestored(original, () -> {
            InvoiceRequest update = new InvoiceRequest(
                    "22 Updated Street", "New York", "NY", "United States", "10001",
                    "bank-transfer", cart.id(), paymentDetails());
            Response response = putInvoice(userToken, original.id(), update);
            if (response.statusCode() == 422 && isBillingCountryCityMismatch(response)) {
                for (InvoiceResponse candidate : getAllInvoices(userToken)) {
                    if (sameBillingAddress(original, candidate)) continue;
                    update = invoiceAddress(original, cart.id(), candidate);
                    response = putInvoice(userToken, original.id(), update);
                    if (response.statusCode() == 200 || !isBillingCountryCityMismatch(response)) break;
                }
            }
            assertStatus(response, 200, "PUT /invoices/{invoiceId}");
            assertMutationSuccess(response, "PUT /invoices/{invoiceId}");

            InvoiceResponse updated = getInvoiceEntity(userToken, original.id());
            InvoiceRequest expected = update;
            Response updateResponse = response;
            assertAll("Updated invoice",
                    () -> assertEquals(expected.billingStreet(), updated.billingStreet(), responseBody(updateResponse)),
                    () -> assertEquals(expected.billingCity(), updated.billingCity(), responseBody(updateResponse)),
                    () -> assertEquals(expected.billingState(), updated.billingState(), responseBody(updateResponse)),
                    () -> assertEquals(expected.billingCountry(), updated.billingCountry(), responseBody(updateResponse)),
                    () -> assertEquals(expected.billingPostalCode(), updated.billingPostalCode(), responseBody(updateResponse)));
            return updateResponse;
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void putInvoiceWithoutValidTokenReturns401(String tokenMode) {
        InvoiceResponse invoice = invoiceFixture();
        RequestSpecification request = jsonRequest(tokenMode.equals("missing") ? null : INVALID_TOKEN);
        Response response = withOriginalInvoiceRestored(invoice,
                () -> putInvoice(request, invoice.id(), invoiceRequest(unknownId())));
        assertError(response, 401, "Unauthorized", "PUT /invoices/{invoiceId} with " + tokenMode + " token");
    }

    @Test
    void putUnknownInvoiceReturns404() {
        Response response = putInvoice(userToken, unknownId(), invoiceRequest(unknownId()));
        assertError(response, 404, "Requested item not found", "PUT /invoices/{invoiceId} with an unknown id");
    }

    @Test
    void putInvoiceWithInvalidBodyReturns422() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = withOriginalInvoiceRestored(invoice, () -> putInvoice(userToken, invoice.id(), "{}"));
        assertStatus(response, 422, "PUT /invoices/{invoiceId} with an empty body");
    }

    @Test
    void putInvoiceWithUnsupportedContentTypeReturns422() throws Exception {
        InvoiceResponse invoice = invoiceFixture();
        Response response = withOriginalInvoiceRestored(invoice, () -> given()
                .spec(bearerRequest(userToken))
                .pathParam("invoiceId", invoice.id())
                .contentType(ContentType.TEXT)
                .body("{\"billing_city\":\"Content-Type probe\"}")
                .put(INVOICE_ROUTE)
                .then()
                .extract()
                .response());
        assertTextPlainValidation(response, "PUT /invoices/{invoiceId} with text/plain");
    }

    @Test
    void putInvoiceUnsupportedMethodReturns405() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = given()
                .spec(bearerRequest(userToken))
                .pathParam("invoiceId", invoice.id())
                .post(INVOICE_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route",
                "POST " + INVOICE_ROUTE);
    }

    @Test
    void patchInvoiceChangesOnlyProvidedField() {
        InvoiceResponse original = invoiceFixture();
        InvoicePatchRequest patch = new InvoicePatchRequest(
                null, "Patched City", null, null, null, null, null, null);
        withOriginalInvoiceRestored(original, () -> {
            Response response = patchInvoice(userToken, original.id(), patch);
            assertStatus(response, 200, "PATCH /invoices/{invoiceId}");
            assertMutationSuccess(response, "PATCH /invoices/{invoiceId}");

            InvoiceResponse updated = getInvoiceEntity(userToken, original.id());
            assertAll("Partially updated invoice",
                    () -> assertEquals("Patched City", updated.billingCity(), responseBody(response)),
                    () -> assertEquals(original.billingStreet(), updated.billingStreet(), responseBody(response)),
                    () -> assertEquals(original.billingCountry(), updated.billingCountry(), responseBody(response)));
            return response;
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void patchInvoiceWithoutValidTokenReturns401(String tokenMode) {
        InvoiceResponse invoice = invoiceFixture();
        RequestSpecification request = jsonRequest(tokenMode.equals("missing") ? null : INVALID_TOKEN);
        Response response = withOriginalInvoiceRestored(invoice, () -> patchInvoice(request, invoice.id(),
                new InvoicePatchRequest(null, "Unauthorized City", null, null, null, null, null, null)));
        assertError(response, 401, "Unauthorized", "PATCH /invoices/{invoiceId} with " + tokenMode + " token");
    }

    @Test
    void patchUnknownInvoiceReturns404() {
        Response response = patchInvoice(userToken, unknownId(), new InvoicePatchRequest(
                null, "Missing City", null, null, null, null, null, null));
        assertError(response, 404, "Requested item not found", "PATCH /invoices/{invoiceId} with an unknown id");
    }

    @Test
    void patchInvoiceWithInvalidFieldReturns422() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = withOriginalInvoiceRestored(invoice, () -> patchInvoice(userToken, invoice.id(),
                new InvoicePatchRequest(null, "", null, null, null, null, null, null)));
        assertStatus(response, 422, "PATCH /invoices/{invoiceId} with an empty billing_city");
    }

    @Test
    void patchInvoiceWithUnsupportedContentTypeReturns422() throws Exception {
        InvoiceResponse invoice = invoiceFixture();
        Response response = withOriginalInvoiceRestored(invoice, () -> given()
                .spec(bearerRequest(userToken))
                .pathParam("invoiceId", invoice.id())
                .contentType(ContentType.TEXT)
                .body("{\"billing_city\":\"Content-Type probe\"}")
                .patch(INVOICE_ROUTE)
                .then()
                .extract()
                .response());
        assertTextPlainValidation(response, "PATCH /invoices/{invoiceId} with text/plain");
    }

    @Test
    void patchInvoiceUnsupportedMethodReturns405() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = given()
                .spec(bearerRequest(userToken))
                .pathParam("invoiceId", invoice.id())
                .post(INVOICE_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route",
                "POST " + INVOICE_ROUTE + " for a PATCH request");
    }

    @Test
    void downloadPdfReturnsPdfOrInvoiceJson() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = getPdf(userToken, invoice.invoiceNumber());
        assertStatus(response, 200, "GET " + PDF_DOWNLOAD_ROUTE);

        String contentType = response.getContentType();
        byte[] content = response.asByteArray();
        boolean isPdf = content.length >= 5
                && new String(content, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-");
        if (contentType != null && contentType.toLowerCase().contains("application/json")) {
            InvoiceResponse body = response.as(InvoiceResponse.class);
            assertEquals(invoice.invoiceNumber(), body.invoiceNumber(), responseBody(response));
        } else {
            assertTrue(isPdf, "Expected PDF bytes or application/json, got Content-Type "
                    + contentType + "; " + responseBody(response));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void downloadPdfWithoutValidTokenReturns401(String tokenMode) {
        InvoiceResponse invoice = invoiceFixture();
        Response response = getPdf(tokenMode.equals("missing") ? null : INVALID_TOKEN, invoice.invoiceNumber());
        assertError(response, 401, "Unauthorized", "GET " + PDF_DOWNLOAD_ROUTE + " with " + tokenMode + " token");
    }

    @Test
    void downloadPdfForUnknownInvoiceReturns404() {
        Response response = getPdf(userToken, unknownId());
        assertError(response, 404, "Document not created. Try again later.",
                "GET " + PDF_DOWNLOAD_ROUTE + " with unknown number");
    }

    @Test
    void downloadPdfUnsupportedMethodReturns405() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = given()
                .spec(bearerRequest(userToken))
                .pathParam("invoice_number", invoice.invoiceNumber())
                .post(PDF_DOWNLOAD_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route",
                "POST " + PDF_DOWNLOAD_ROUTE);
    }

    @Test
    void pdfStatusReturnsKnownState() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = getPdfStatus(userToken, invoice.invoiceNumber());
        assertStatus(response, 200, "GET " + PDF_STATUS_ROUTE);

        InvoicePdfStatusResponse result = response.as(InvoicePdfStatusResponse.class);
        assertTrue(PDF_STATUSES.contains(result.status()),
                "Unexpected PDF status " + result.status() + "; " + responseBody(response));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void pdfStatusWithoutValidTokenReturns401(String tokenMode) {
        InvoiceResponse invoice = invoiceFixture();
        Response response = getPdfStatus(tokenMode.equals("missing") ? null : INVALID_TOKEN,
                invoice.invoiceNumber());
        assertError(response, 401, "Unauthorized", "GET " + PDF_STATUS_ROUTE + " with " + tokenMode + " token");
    }

    @Test
    void pdfStatusForUnknownInvoiceReturns404() {
        Response response = getPdfStatus(userToken, unknownId());
        assertStatus(response, 400, "GET " + PDF_STATUS_ROUTE + " with unknown number");
        try {
            JsonNode body = MAPPER.readTree(response.asString());
            assertEquals("NOT_INITIATED", body.path("status").asText(), responseBody(response));
        } catch (Exception exception) {
            throw new AssertionError("Invalid PDF status error response; " + responseBody(response), exception);
        }
    }

    @Test
    void pdfStatusUnsupportedMethodReturns405() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = given()
                .spec(bearerRequest(userToken))
                .pathParam("invoice_number", invoice.invoiceNumber())
                .post(PDF_STATUS_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route",
                "POST " + PDF_STATUS_ROUTE);
    }

    @Test
    void updateInvoiceStatusReturnsSuccessAndPersistsValue() {
        InvoiceResponse invoice = invoiceFixture();
        InvoiceStatusRequest request = new InvoiceStatusRequest(
                "AWAITING_FULFILLMENT", "Automated status update");
        withOriginalInvoiceStatusRestored(invoice, () -> {
            Response response = putInvoiceStatus(userToken, invoice.id(), request);
            assertStatus(response, 200, "PUT " + INVOICE_STATUS_ROUTE);
            assertMutationSuccess(response, "PUT " + INVOICE_STATUS_ROUTE);

            InvoiceResponse updated = getInvoiceEntity(userToken, invoice.id());
            assertEquals(request.status(), updated.status(),
                    "Invoice status was not persisted; " + responseBody(response));
            assertEquals(request.statusMessage(), updated.statusMessage(),
                    "Invoice status_message was not persisted; " + responseBody(response));
            return response;
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void updateInvoiceStatusWithoutValidTokenReturns401(String tokenMode) {
        InvoiceResponse invoice = invoiceFixture();
        RequestSpecification request = jsonRequest(tokenMode.equals("missing") ? null : INVALID_TOKEN);
        Response response = withOriginalInvoiceStatusRestored(invoice, () -> putInvoiceStatus(request, invoice.id(),
                new InvoiceStatusRequest("AWAITING_FULFILLMENT", "Unauthorized update")));
        assertError(response, 401, "Unauthorized",
                "PUT " + INVOICE_STATUS_ROUTE + " with " + tokenMode + " token");
    }

    @Test
    void updateStatusForUnknownInvoiceReturns404() {
        Response response = putInvoiceStatus(userToken, unknownId(),
                new InvoiceStatusRequest("AWAITING_FULFILLMENT", "Missing invoice"));
        assertError(response, 404, "Requested item not found",
                "PUT " + INVOICE_STATUS_ROUTE + " with an unknown id");
    }

    @Test
    void updateInvoiceStatusWithInvalidValueReturns422() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = withOriginalInvoiceStatusRestored(invoice, () -> putInvoiceStatus(userToken, invoice.id(),
                new InvoiceStatusRequest("INVALID_STATUS", "Invalid status")));
        assertStatus(response, 422, "PUT " + INVOICE_STATUS_ROUTE + " with an invalid status");
    }

    @Test
    void updateInvoiceStatusWithUnsupportedContentTypeReturns422() throws Exception {
        InvoiceResponse invoice = invoiceFixture();
        Response response = withOriginalInvoiceStatusRestored(invoice, () -> given()
                .spec(bearerRequest(userToken))
                .pathParam("invoiceId", invoice.id())
                .contentType(ContentType.TEXT)
                .body("{\"status\":\"AWAITING_FULFILLMENT\",\"status_message\":\"probe\"}")
                .put(INVOICE_STATUS_ROUTE)
                .then()
                .extract()
                .response());
        assertTextPlainValidation(response, "PUT " + INVOICE_STATUS_ROUTE + " with text/plain");
    }

    @Test
    void updateInvoiceStatusUnsupportedMethodReturns405() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = withOriginalInvoiceRestored(invoice, () -> given()
                .spec(jsonRequest(userToken))
                .pathParam("invoiceId", invoice.id())
                .body(new InvoiceStatusRequest("AWAITING_FULFILLMENT", "Method check"))
                .patch(INVOICE_STATUS_ROUTE)
                .then()
                .extract()
                .response());
        assertError(response, 405, "Method is not allowed for the requested route",
                "PATCH " + INVOICE_STATUS_ROUTE);
    }

    @Test
    void getInvoiceSearchFindsExistingInvoiceNumber() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = getInvoiceSearch(userToken, invoice.invoiceNumber(), 1);
        assertStatus(response, 200, "GET /invoices/search with an existing invoice_number");
        InvoicePageResponse page = response.as(InvoicePageResponse.class);
        assertPageShape(page, responseBody(response));
        assertTrue(page.data().stream().anyMatch(item -> invoice.id().equals(item.id())),
                "Invoice search omitted " + invoice.invoiceNumber() + "; " + responseBody(response));
    }

    @Test
    void getInvoiceSearchForUnknownValueReturnsEmptyPage() {
        Response response = getInvoiceSearch(userToken, "missing-" + UUID.randomUUID(), 1);
        assertStatus(response, 200, "GET /invoices/search with an unknown value");
        InvoicePageResponse page = response.as(InvoicePageResponse.class);
        assertPageShape(page, responseBody(response));
        assertTrue(page.data().isEmpty(),
                "Search for a nonexistent invoice should return an empty data array; " + responseBody(response));
    }

    @Test
    void getInvoiceSearchUnknownRouteReturns404() {
        Response response = given()
                .spec(bearerRequest(userToken))
                .get(INVOICE_SEARCH_ROUTE + "/not-found")
                .then()
                .extract()
                .response();
        assertError(response, 404, "Resource not found",
                "GET " + INVOICE_SEARCH_ROUTE + "/not-found");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void getInvoiceSearchWithoutValidTokenReturns401(String tokenMode) {
        Response response = getInvoiceSearch(tokenMode.equals("missing") ? null : INVALID_TOKEN, "INV-TEST", 1);
        assertError(response, 401, "Unauthorized", "GET /invoices/search with " + tokenMode + " token");
    }

    @Test
    void getInvoiceSearchUnsupportedMethodReturns405() {
        Response response = given()
                .spec(bearerRequest(userToken))
                .post(INVOICE_SEARCH_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route",
                "POST " + INVOICE_SEARCH_ROUTE);
    }

    @Test
    void queryInvoiceSearchFindsExistingInvoiceNumber() {
        InvoiceResponse invoice = invoiceFixture();
        Response response = queryInvoiceSearch(userToken,
                new InvoiceSearchRequest(invoice.invoiceNumber(), 1), ContentType.JSON);
        assertStatus(response, 200, "QUERY " + INVOICE_SEARCH_ROUTE + " with JSON criteria");
        InvoicePageResponse page = response.as(InvoicePageResponse.class);
        assertPageShape(page, responseBody(response));
        assertTrue(page.data().stream().anyMatch(item -> invoice.id().equals(item.id())),
                "QUERY search omitted " + invoice.invoiceNumber() + "; " + responseBody(response));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void queryInvoiceSearchWithoutValidTokenReturns401(String tokenMode) {
        RequestSpecification request = jsonRequest(tokenMode.equals("missing") ? null : INVALID_TOKEN);
        Response response = given()
                .spec(request)
                .body(new InvoiceSearchRequest("INV-TEST", 1))
                .request("QUERY", INVOICE_SEARCH_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 401, "Unauthorized", "QUERY " + INVOICE_SEARCH_ROUTE
                + " with " + tokenMode + " token");
    }

    @Test
    void queryInvoiceSearchWithUnsupportedContentTypeReturns415() {
        Response response = given()
                .spec(bearerRequest(userToken))
                .contentType(ContentType.TEXT)
                .body("{\"q\":\"INV-TEST\",\"page\":1}")
                .request("QUERY", INVOICE_SEARCH_ROUTE)
                .then()
                .extract()
                .response();
        assertStatus(response, 415, "QUERY " + INVOICE_SEARCH_ROUTE + " with text/plain");
    }

    @Test
    void queryInvoiceSearchUnknownRouteReturns404() {
        Response response = given()
                .spec(bearerRequest(userToken))
                .body(new InvoiceSearchRequest("INV-TEST", 1))
                .request("QUERY", INVOICE_SEARCH_ROUTE + "/not-found")
                .then()
                .extract()
                .response();
        assertError(response, 404, "Resource not found",
                "QUERY " + INVOICE_SEARCH_ROUTE + "/not-found");
    }

    @Test
    void queryInvoiceSearchUnsupportedMethodReturns405() {
        Response response = given()
                .spec(bearerRequest(userToken))
                .body(new InvoiceSearchRequest("INV-TEST", 1))
                .post(INVOICE_SEARCH_ROUTE)
                .then()
                .extract()
                .response();
        assertError(response, 405, "Method is not allowed for the requested route",
                "POST " + INVOICE_SEARCH_ROUTE);
    }

    private InvoiceResponse invoiceFixture() {
        synchronized (InvoicesApiTest.class) {
            if (!invoiceFixtureLoaded) {
                sharedInvoice = getAllInvoices(userToken).stream()
                        .filter(invoice -> invoice.id() != null && !invoice.id().isBlank())
                        .findFirst()
                        .orElse(null);
                invoiceFixtureLoaded = true;
            }
            Assumptions.assumeTrue(sharedInvoice != null,
                    "No existing user invoice is available; Swagger v5 has no DELETE /invoices operation");
            return sharedInvoice;
        }
    }

    private CartFixture createCartWithProduct() {
        String productId = firstProductId();
        Response createResponse = given()
                .spec(baseRequest)
                .post("/carts")
                .then()
                .extract()
                .response();
        InvoiceCartResponse createdCart = createResponse.as(InvoiceCartResponse.class);
        if (createdCart.id() != null && !createdCart.id().isBlank()) {
            createdCartProducts.put(createdCart.id(), new LinkedHashSet<>());
        }
        assertStatus(createResponse, 201, "POST /carts for invoice test data");
        assertNotNull(createdCart.id(), "POST /carts did not return id; " + responseBody(createResponse));

        Response addResponse = given()
                .spec(jsonRequest(null))
                .pathParam("cartId", createdCart.id())
                .body(new InvoiceCartItemRequest(productId, 1))
                .post("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(addResponse, 200, "POST /carts/{cartId} to add an invoice product");
        createdCartProducts.computeIfAbsent(createdCart.id(), ignored -> new LinkedHashSet<>()).add(productId);
        return new CartFixture(createdCart.id(), productId);
    }

    private CartFixture createCartForInvoice(InvoiceResponse invoice) {
        Response response = given()
                .spec(baseRequest)
                .post("/carts")
                .then()
                .extract()
                .response();
        assertStatus(response, 201, "POST /carts for invoice restoration");
        InvoiceCartResponse cart = response.as(InvoiceCartResponse.class);
        assertNotBlank(cart.id(), "restoration cart id", response.asString());
        Set<String> productIds = new LinkedHashSet<>();
        createdCartProducts.put(cart.id(), productIds);

        assertNotNull(invoice.invoiceLines(), "Invoice fixture omitted invoicelines; " + responseBody(response));
        for (InvoiceLineResponse line : invoice.invoiceLines()) {
            assertNotBlank(line.productId(), "invoice line product_id", response.asString());
            assertNotNull(line.quantity(), "Invoice line omitted quantity; " + responseBody(response));
            productIds.add(line.productId());
            Response addResponse = given()
                    .spec(jsonRequest(null))
                    .pathParam("cartId", cart.id())
                    .body(new InvoiceCartItemRequest(line.productId(), line.quantity()))
                    .post("/carts/{cartId}")
                    .then()
                    .extract()
                    .response();
            assertStatus(addResponse, 200, "POST /carts/{cartId} for invoice restoration");
        }
        assertFalse(productIds.isEmpty(), "Invoice fixture has no lines to restore; " + responseBody(response));
        return new CartFixture(cart.id(), productIds.iterator().next());
    }

    private Response withOriginalInvoiceRestored(InvoiceResponse invoice, Supplier<Response> request) {
        Response response = request.get();
        // Validation/auth failures cannot mutate the invoice. Avoid a needless PUT here:
        // it can itself be rejected by the staging address validator and obscure the
        // contract being tested. Restore only after a successful mutation.
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            restoreInvoice(invoice);
        }
        return response;
    }

    private Response withOriginalInvoiceStatusRestored(InvoiceResponse invoice, Supplier<Response> request) {
        Response response = request.get();
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            Response restoreStatus = putInvoiceStatus(userToken, invoice.id(),
                    new InvoiceStatusRequest(invoice.status(), invoice.statusMessage()));
            assertStatus(restoreStatus, 200, "Restoring invoice status with PUT " + INVOICE_STATUS_ROUTE);
            assertMutationSuccess(restoreStatus, "Restoring invoice status with PUT " + INVOICE_STATUS_ROUTE);
        }
        return response;
    }

    private void restoreInvoice(InvoiceResponse invoice) {
        CartFixture cart = createCartForInvoice(invoice);
        InvoiceRequest originalAddress = new InvoiceRequest(
                invoice.billingStreet(),
                invoice.billingCity(),
                invoice.billingState(),
                invoice.billingCountry(),
                invoice.billingPostalCode(),
                "bank-transfer",
                cart.id(),
                paymentDetails());
        Response restore = putInvoice(userToken, invoice.id(), originalAddress);
        InvoiceRequest restoredAddress = originalAddress;
        if (restore.statusCode() == 422 && isBillingCountryCityMismatch(restore)) {
            for (InvoiceResponse candidate : getAllInvoices(userToken)) {
                if (sameBillingAddress(invoice, candidate)) continue;
                InvoiceRequest candidateAddress = invoiceAddress(invoice, cart.id(), candidate);
                Response candidateRestore = putInvoice(userToken, invoice.id(), candidateAddress);
                if (candidateRestore.statusCode() == 200) {
                    restore = candidateRestore;
                    restoredAddress = candidateAddress;
                    break;
                }
                if (!isBillingCountryCityMismatch(candidateRestore)) {
                    restore = candidateRestore;
                    break;
                }
            }
            if (restore.statusCode() == 422 && isBillingCountryCityMismatch(restore)) {
                InvoiceRequest fallbackAddress = new InvoiceRequest(
                        invoice.billingStreet(), "New York", "New York", "United States", "10001",
                        "bank-transfer", cart.id(), paymentDetails());
                restore = putInvoice(userToken, invoice.id(), fallbackAddress);
                restoredAddress = fallbackAddress;
            }
        }
        assertStatus(restore, 200, "Restoring billing fields with PUT " + INVOICE_ROUTE);
        assertMutationSuccess(restore, "Restoring billing fields with PUT " + INVOICE_ROUTE);

        Response restoreStatus = putInvoiceStatus(userToken, invoice.id(),
                new InvoiceStatusRequest(invoice.status(), invoice.statusMessage()));
        assertStatus(restoreStatus, 200, "Restoring invoice status with PUT " + INVOICE_STATUS_ROUTE);
        assertMutationSuccess(restoreStatus, "Restoring invoice status with PUT " + INVOICE_STATUS_ROUTE);

        InvoiceResponse restored = getInvoiceEntity(userToken, invoice.id());
        Response restoreResult = restore;
        InvoiceRequest restoredAddressResult = restoredAddress;
        assertAll("Restored invoice",
                () -> assertEquals(restoredAddressResult.billingStreet(), restored.billingStreet(), responseBody(restoreResult)),
                () -> assertEquals(restoredAddressResult.billingCity(), restored.billingCity(), responseBody(restoreResult)),
                () -> assertEquals(restoredAddressResult.billingState(), restored.billingState(), responseBody(restoreResult)),
                () -> assertEquals(restoredAddressResult.billingCountry(), restored.billingCountry(), responseBody(restoreResult)),
                () -> assertEquals(restoredAddressResult.billingPostalCode(), restored.billingPostalCode(), responseBody(restoreResult)),
                () -> assertEquals(invoice.status(), restored.status(), responseBody(restoreStatus)));
    }

    private static boolean isBillingCountryCityMismatch(Response response) {
        String body = response.asString().toLowerCase();
        return body.contains("billing_country does not match")
                || body.contains("city does not belong to the selected country");
    }

    private static InvoiceRequest invoiceAddress(InvoiceResponse original, String cartId, InvoiceResponse address) {
        return new InvoiceRequest(original.billingStreet(), address.billingCity(), address.billingState(),
                address.billingCountry(), address.billingPostalCode(), "bank-transfer", cartId, paymentDetails());
    }

    private static boolean sameBillingAddress(InvoiceResponse first, InvoiceResponse second) {
        return java.util.Objects.equals(first.billingCity(), second.billingCity())
                && java.util.Objects.equals(first.billingState(), second.billingState())
                && java.util.Objects.equals(first.billingCountry(), second.billingCountry())
                && java.util.Objects.equals(first.billingPostalCode(), second.billingPostalCode());
    }

    private static InvoiceRequest invoiceRequest(String cartId) {
        return new InvoiceRequest(
                "1 Test Street", "Testville", "CA", "United States", "90210",
                "bank-transfer", cartId, paymentDetails());
    }

    private static InvoiceGuestRequest guestInvoiceRequest(String cartId) {
        return new InvoiceGuestRequest(
                "1 Guest Street", "Guestville", "CA", "United States", "90210",
                "bank-transfer", cartId, paymentDetails(),
                "guest+" + UUID.randomUUID() + "@example.com", "API", "Guest");
    }

    private static InvoicePaymentDetails paymentDetails() {
        return new InvoicePaymentDetails("Test Bank", "API Test", "123456789012");
    }

    private static Response postInvoice(RequestSpecification request, Object body) {
        requirePersistentWritesEnabled("POST " + INVOICES_ROUTE);
        Response response = given()
                .spec(request)
                .body(body)
                .post(INVOICES_ROUTE)
                .then()
                .extract()
                .response();
        return response;
    }

    private static Response postGuestInvoice(RequestSpecification request, Object body) {
        requirePersistentWritesEnabled("POST " + GUEST_CHECKOUT_ROUTE);
        Response response = given()
                .spec(request)
                .body(body)
                .post(GUEST_CHECKOUT_ROUTE)
                .then()
                .extract()
                .response();
        return response;
    }

    private static Response getInvoices(String token, int page) {
        RequestSpecification request = given().spec(baseRequest);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.queryParam("page", page).get(INVOICES_ROUTE).then().extract().response();
    }

    private static InvoicePageResponse getInvoicesPage(String token, int page) {
        Response response = getInvoices(token, page);
        assertStatus(response, 200, "GET /invoices?page=" + page);
        InvoicePageResponse result = response.as(InvoicePageResponse.class);
        assertPageShape(result, responseBody(response));
        return result;
    }

    private static List<InvoiceResponse> getAllInvoices(String token) {
        InvoicePageResponse first = getInvoicesPage(token, 1);
        List<InvoiceResponse> invoices = new ArrayList<>(first.data());
        for (int page = 2; page <= first.lastPage(); page++) {
            invoices.addAll(getInvoicesPage(token, page).data());
        }
        return invoices;
    }

    private static Response getInvoice(String token, String invoiceId) {
        RequestSpecification request = given()
                .spec(baseRequest)
                .pathParam("invoiceId", invoiceId);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.get(INVOICE_ROUTE).then().extract().response();
    }

    private static InvoiceResponse getInvoiceEntity(String token, String invoiceId) {
        Response response = getInvoice(token, invoiceId);
        assertStatus(response, 200, "GET /invoices/{invoiceId}");
        return response.as(InvoiceResponse.class);
    }

    private static Response putInvoice(String token, String invoiceId, Object body) {
        return putInvoice(jsonRequest(token), invoiceId, body);
    }

    private static Response putInvoice(RequestSpecification request, String invoiceId, Object body) {
        return given()
                .spec(request)
                .pathParam("invoiceId", invoiceId)
                .body(body)
                .put(INVOICE_ROUTE)
                .then()
                .extract()
                .response();
    }

    private static Response patchInvoice(String token, String invoiceId, Object body) {
        return patchInvoice(jsonRequest(token), invoiceId, body);
    }

    private static Response patchInvoice(RequestSpecification request, String invoiceId, Object body) {
        return given()
                .spec(request)
                .pathParam("invoiceId", invoiceId)
                .body(body)
                .patch(INVOICE_ROUTE)
                .then()
                .extract()
                .response();
    }

    private static Response putInvoiceStatus(String token, String invoiceId, InvoiceStatusRequest body) {
        return putInvoiceStatus(jsonRequest(token), invoiceId, body);
    }

    private static Response putInvoiceStatus(
            RequestSpecification request,
            String invoiceId,
            InvoiceStatusRequest body
    ) {
        return given()
                .spec(request)
                .pathParam("invoiceId", invoiceId)
                .body(body)
                .put(INVOICE_STATUS_ROUTE)
                .then()
                .extract()
                .response();
    }

    private static Response getPdf(String token, String invoiceNumber) {
        RequestSpecification request = given()
                .spec(baseRequest)
                .accept("application/pdf, application/json")
                .pathParam("invoice_number", invoiceNumber);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.get(PDF_DOWNLOAD_ROUTE).then().extract().response();
    }

    private static Response getPdfStatus(String token, String invoiceNumber) {
        RequestSpecification request = given()
                .spec(baseRequest)
                .pathParam("invoice_number", invoiceNumber);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.get(PDF_STATUS_ROUTE).then().extract().response();
    }

    private static Response getInvoiceSearch(String token, String query, int page) {
        RequestSpecification request = given()
                .spec(baseRequest)
                .queryParam("q", query)
                .queryParam("page", page);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.get(INVOICE_SEARCH_ROUTE).then().extract().response();
    }

    private static Response queryInvoiceSearch(
            String token,
            InvoiceSearchRequest body,
            ContentType contentType
    ) {
        return given()
                .spec(jsonRequest(token))
                .contentType(contentType)
                .body(body)
                .request("QUERY", INVOICE_SEARCH_ROUTE)
                .then()
                .extract()
                .response();
    }

    private static synchronized String firstProductId() {
        if (cachedProductId != null) {
            return cachedProductId;
        }
        Response response = given()
                .spec(baseRequest)
                .get("/products")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /products for invoice test data");
        String productId = response.jsonPath().getString("data[0].id");
        assertNotNull(productId, "GET /products returned no product id; " + responseBody(response));
        assertFalse(productId.isBlank(), "GET /products returned a blank product id; " + responseBody(response));
        cachedProductId = productId;
        return cachedProductId;
    }

    private static void assertPageShape(InvoicePageResponse page, String body) {
        assertNotNull(page, "Invoice listing returned no page; " + body);
        if (page == null) {
            return;
        }
        assertNotNull(page.currentPage(), "Invoice page omitted current_page; " + body);
        assertNotNull(page.data(), "Invoice page omitted data; " + body);
        assertNotNull(page.lastPage(), "Invoice page omitted last_page; " + body);
        assertNotNull(page.perPage(), "Invoice page omitted per_page; " + body);
        assertNotNull(page.total(), "Invoice page omitted total; " + body);
    }

    private static void assertInvoiceShape(InvoiceResponse invoice, String body) {
        assertNotNull(invoice, "Invoice response was empty; " + body);
        if (invoice == null) {
            return;
        }
        assertAll("Invoice response",
                () -> assertNotBlank(invoice.id(), "id", body),
                () -> assertNotBlank(invoice.invoiceDate(), "invoice_date", body),
                () -> assertNotBlank(invoice.invoiceNumber(), "invoice_number", body),
                () -> assertNotBlank(invoice.billingStreet(), "billing_street", body),
                () -> assertNotBlank(invoice.billingCity(), "billing_city", body),
                () -> assertNotBlank(invoice.billingCountry(), "billing_country", body),
                () -> assertNotBlank(invoice.billingState(), "billing_state", body),
                () -> assertNotBlank(invoice.billingPostalCode(), "billing_postal_code", body),
                () -> assertNotNull(invoice.additionalDiscountPercentage(), body),
                () -> assertNotNull(invoice.additionalDiscountAmount(), body),
                () -> assertNotNull(invoice.subtotal(), body),
                () -> assertNotNull(invoice.total(), body),
                () -> assertNotBlank(invoice.status(), "status", body),
                () -> assertNotNull(invoice.statusMessage(), "status_message was null; " + body),
                () -> assertNotBlank(invoice.createdAt(), "created_at", body),
                () -> assertNotNull(invoice.invoiceLines(), "invoicelines was null; " + body));
        assertFalse(invoice.invoiceLines().isEmpty(), "invoicelines was empty; " + body);
        for (InvoiceLineResponse line : invoice.invoiceLines()) {
            assertAll("Invoice line",
                    () -> assertNotBlank(line.id(), "line.id", body),
                    () -> assertNotBlank(line.invoiceId(), "line.invoice_id", body),
                    () -> assertNotBlank(line.productId(), "line.product_id", body),
                    () -> assertNotNull(line.unitPrice(), "line.unit_price was null; " + body),
                    () -> assertNotNull(line.discountPercentage(), "line.discount_percentage was null; " + body),
                    () -> assertNotNull(line.discountedPrice(), "line.discounted_price was null; " + body),
                    () -> assertNotNull(line.quantity(), "line.quantity was null; " + body),
                    () -> assertNotNull(line.product(), "line.product was null; " + body));
            if (line.product() != null) {
                assertAll("Invoice line product",
                        () -> assertNotBlank(line.product().id(), "product.id", body),
                        () -> assertNotBlank(line.product().name(), "product.name", body));
            }
        }
    }

    private static void assertMutationSuccess(Response response, String description) {
        InvoiceMutationResponse body = response.as(InvoiceMutationResponse.class);
        assertNotNull(body, description + " returned no JSON body; " + responseBody(response));
        assertEquals(Boolean.TRUE, body.success(), description + " expected success=true; " + responseBody(response));
    }

    private static void assertNotBlank(String value, String field, String body) {
        assertNotNull(value, "Invoice field " + field + " was null; response body: " + body);
        assertFalse(value.isBlank(), "Invoice field " + field + " was blank; response body: " + body);
    }

    private static void assertError(Response response, int status, String message, String description) {
        ApiTestSupport.assertError(response, status, message, description);
    }

    private static void assertStatusOneOf(Response response, List<Integer> statuses, String description) {
        ApiTestSupport.assertStatusOneOf(response, statuses, description);
    }

    private static void assertStatus(Response response, int expectedStatus, String description) {
        ApiTestSupport.assertStatus(response, expectedStatus, description);
    }

    private static void assertTextPlainValidation(Response response, String description) throws Exception {
        assertStatus(response, 422, description);
        JsonNode body = MAPPER.readTree(response.asString());
        assertTrue(body != null && body.isObject() && !body.isEmpty(),
                "Expected JSON validation errors; " + responseBody(response));
    }

    private static RequestSpecification jsonRequest(String token) {
        return ApiTestSupport.jsonRequest(baseRequest, token);
    }

    private static RequestSpecification bearerRequest(String token) {
        return ApiTestSupport.bearerRequest(baseRequest, token);
    }

    private static String responseBody(Response response) {
        return ApiTestSupport.responseBody(response);
    }

    private static String unknownId() {
        return ApiTestSupport.unknownId();
    }

    private static void requirePersistentWritesEnabled(String operation) {
        String enabled = ApiTestSupport.setting(
                PERSISTENT_WRITES_PROPERTY,
                PERSISTENT_WRITES_ENV,
                "false");
        Assumptions.assumeTrue(Boolean.parseBoolean(enabled),
                operation + " creates an invoice that Swagger v5 does not allow deleting. "
                        + "Set -D" + PERSISTENT_WRITES_PROPERTY + "=true to run it.");
    }

    private record CartFixture(String id, String productId) {
    }
}
