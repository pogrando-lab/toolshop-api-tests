package com.example.postcode;

import com.example.support.ApiTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import static com.example.support.TestChecks.*;

public class PostcodeApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ROUTE = "/postcode-lookup";
    private static RequestSpecification base;

    @BeforeClass
    static void configure() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "postcode");
        base = ApiTestSupport.baseRequest("postcode");
    }

    @Test
    void lookupWithoutHouseNumberReturnsAddress() throws Exception {
        Response response = lookup("Germany", "10115", null, "application/json");
        assertStatus(response, 200, "postcode lookup without house_number");
        assertAddress(response);
    }

    @Test
    void lookupWithHouseNumberReturnsAddress() throws Exception {
        Response response = lookup("Germany", "10115", "10", "application/json");
        assertStatus(response, 200, "postcode lookup with house_number");
        assertAddress(response);
    }

    @Test
    void rejectsMissingEmptyAndOversizedRequiredParameters() {
        assertStatus(lookup(null, "10115", null, "application/json"), 422, "missing country");
        assertStatus(lookup("Germany", null, null, "application/json"), 422, "missing postcode");
        assertStatus(lookup("", "10115", null, "application/json"), 422, "empty country");
        assertStatus(lookup("Germany", "", null, "application/json"), 422, "empty postcode");
        assertStatus(lookup("G".repeat(41), "10115", null, "application/json"), 422, "country exceeds maxLength 40");
        assertStatus(lookup("Germany", "1".repeat(11), null, "application/json"), 422, "postcode exceeds maxLength 10");
    }

    @Test
    void honorsAcceptHeader() throws Exception {
        Response response = lookup("Germany", "10115", null, "*/*");
        assertStatus(response, 200, "postcode lookup with Accept */*");
        assertAddress(response);
    }

    @Test
    void rejectsUnsupportedMethodAndUnknownRoute() {
        assertStatus(ApiTestSupport.request(base).post(ROUTE), 405, "POST method check");
        assertStatus(ApiTestSupport.request(base).get("/postcode-lookup/not-found"), 404, "unknown postcode route");
    }

    private static Response lookup(String country, String postcode, String houseNumber, String accept) {
        var request = ApiTestSupport.request(base).accept(accept);
        if (country != null) request.queryParam("country", country);
        if (postcode != null) request.queryParam("postcode", postcode);
        if (houseNumber != null) request.queryParam("house_number", houseNumber);
        return request.get(ROUTE);
    }

    private static void assertAddress(Response response) throws Exception {
        JsonNode body = MAPPER.readTree(response.asString());
        for (String field : new String[]{"street", "house_number", "city", "state", "country", "postcode"}) {
            assertTrue(body.has(field) && body.get(field).isTextual(),
                    "Expected string field " + field + "; " + ApiTestSupport.responseBody(response));
        }
        assertFalse(body.path("street").asText().isBlank(), "Blank street; " + ApiTestSupport.responseBody(response));
        assertFalse(body.path("city").asText().isBlank(), "Blank city; " + ApiTestSupport.responseBody(response));
        assertFalse(body.path("country").asText().isBlank(), "Blank country; " + ApiTestSupport.responseBody(response));
        assertFalse(body.path("postcode").asText().isBlank(), "Blank postcode; " + ApiTestSupport.responseBody(response));
    }

    private static void assertStatus(Response response, int expected, String description) {
        ApiTestSupport.assertStatus(response, expected, description);
    }
}
