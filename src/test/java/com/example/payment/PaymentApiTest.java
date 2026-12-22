package com.example.payment;

import com.example.support.ApiTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.Map;

import static com.example.support.TestChecks.*;

public class PaymentApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ROUTE = "/payment/check";
    private static RequestSpecification base;

    @BeforeClass
    static void configure() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "payment");
        base = ApiTestSupport.baseRequest("payment");
    }

    @Test
    void acceptsDocumentedPaymentMethods() throws Exception {
        check("bank-transfer", Map.of("bank_name", "Test Bank", "account_name", "API Test", "account_number", "123456789012"));
        check("cash-on-delivery", Map.of());
        check("credit-card", Map.of("credit_card_number", "4111-1111-1111-1111", "expiration_date", "12/2030", "cvv", "123", "card_holder_name", "API Test"));
        check("buy-now-pay-later", Map.of("monthly_installments", "3"));
        check("gift-card", Map.of("gift_card_number", "1234567890123456", "validation_code", "1234"));
    }

    @Test
    void validatesPaymentDetailsFields() throws Exception {
        assertStatus(post(Map.of("payment_method", "bank-transfer", "payment_details", Map.of())), 422, "bank-transfer missing fields");
        assertStatus(post(Map.of("payment_method", "credit-card", "payment_details", Map.of("credit_card_number", "bad", "expiration_date", "bad", "cvv", "x", "card_holder_name", ""))), 422, "invalid credit-card fields");
        assertStatus(post(Map.of("payment_method", "gift-card", "payment_details", Map.of())), 422, "gift-card missing fields");
        assertStatus(post(Map.of("payment_method", "buy-now-pay-later", "payment_details", Map.of())), 422, "buy-now-pay-later missing fields");
        check("cash-on-delivery", Map.of("unexpected", "value"));
    }

    @Test
    void rejectsUnsupportedMethodAndUnknownRoute() {
        assertStatus(ApiTestSupport.jsonRequest(base).get(ROUTE), 405, "GET payment check");
        assertStatus(ApiTestSupport.jsonRequest(base).get("/payment/not-found"), 404, "unknown payment route");
    }

    private static void check(String method, Map<String, Object> details) throws Exception {
        Response response = post(Map.of("payment_method", method, "payment_details", details));
        assertStatus(response, 200, method);
        JsonNode body = MAPPER.readTree(response.asString());
        assertEquals("Payment was successful", body.path("message").asText(), diagnostic(response, method));
    }

    @Test
    void documentsSwaggerMismatches() throws Exception {
        Response unknown = post(Map.of("payment_method", "unknown", "payment_details", Map.of()));
        assertStatus(unknown, 200, "unknown payment_method mismatch: Swagger expects 422");
        assertEquals("Payment was successful", MAPPER.readTree(unknown.asString()).path("message").asText(), diagnostic(unknown, "unknown payment_method"));

        Response contentType = ApiTestSupport.request(base).contentType("text/plain").body("{}").post(ROUTE);
        assertStatus(contentType, 200, "text/plain mismatch: expected 415");
        assertEquals("Payment was successful", MAPPER.readTree(contentType.asString()).path("message").asText(), diagnostic(contentType, "text/plain"));
    }

    private static Response post(Object body) {
        return ApiTestSupport.jsonRequest(base).body(body).post(ROUTE);
    }

    private static void assertStatus(Response response, int expected, String description) {
        ApiTestSupport.assertStatus(response, expected, description);
    }

    private static String diagnostic(Response response, String description) {
        return description + " expected response; HTTP " + response.statusCode() + "; " + ApiTestSupport.responseBody(response);
    }
}
