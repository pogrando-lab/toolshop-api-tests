package com.example.productspec;

import com.example.support.ApiTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProductSpecApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String LIST = "/products/%s/specs";
    private static RequestSpecification base;
    private static String productId;

    @BeforeAll
    static void configure() throws Exception {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "productSpec");
        base = ApiTestSupport.baseRequest("productSpec");
        Response products = ApiTestSupport.jsonRequest(base).get("/products?page=1");
        ApiTestSupport.assertStatus(products, 200, "GET products fixture");
        JsonNode data = MAPPER.readTree(products.asString()).path("data");
        assertTrue(data.isArray() && !data.isEmpty(),
                "Product catalog is empty; Product Spec tests require an existing product fixture. "
                        + ApiTestSupport.responseBody(products));
        productId = data.path(0).path("id").asText();
        assertFalse(productId.isBlank(), "First product has no id; " + ApiTestSupport.responseBody(products));
    }

    @Test
    void listSpecificationsForProduct() throws Exception {
        Response response = ApiTestSupport.jsonRequest(base).get(LIST.formatted(productId));
        assertStatus(response, 200, "GET product specs");
        JsonNode specs = MAPPER.readTree(response.asString());
        assertTrue(specs.isArray(), "Expected specification array; " + ApiTestSupport.responseBody(response));
        for (JsonNode spec : specs) assertSpec(spec, response, productId);
    }

    @Test
    void rejectsUnauthenticatedCreateAndInvalidBody() {
        Map<String, Object> body = Map.of("spec_name", "Test", "spec_value", "1.5", "spec_unit", "kg");
        assertStatus(ApiTestSupport.jsonRequest(base).body(body).post(LIST.formatted(productId)), 401, "POST specs without auth");
        String token = ApiTestSupport.loginFresh(base,
                ApiTestSupport.accountSetting("productSpec", "admin", "email", ApiTestSupport.defaultAccountEmail("admin")),
                ApiTestSupport.accountSetting("productSpec", "admin", "password", ""), "admin");
        assertStatus(ApiTestSupport.jsonRequest(base, token).body(Map.of()).post(LIST.formatted(productId)), 422, "POST specs empty body as admin");
    }

    @Test
    void rejectsUnauthenticatedUpdateAndDelete() {
        String unknownSpecPath = LIST.formatted(productId) + "/" + ApiTestSupport.unknownId();
        assertStatus(ApiTestSupport.jsonRequest(base).body(Map.of("spec_name", "x", "spec_value", "y"))
                .put(unknownSpecPath), 401, "PUT unknown spec without auth");
        assertStatus(ApiTestSupport.request(base).delete(unknownSpecPath), 401, "DELETE unknown spec without auth");
    }

    @Test
    void getProductSpecNames() throws Exception {
        Response response = ApiTestSupport.jsonRequest(base).get("/product-specs/names");
        assertStatus(response, 200, "GET /product-specs/names");
        JsonNode body = MAPPER.readTree(response.asString());
        assertTrue(body.isArray() || body.isObject(), "Unexpected spec names response; " + ApiTestSupport.responseBody(response));
    }

    @Test
    void createsReadsUpdatesAndDeletesSpecificationWhenOptedIn() throws Exception {
        Assumptions.assumeTrue(Boolean.parseBoolean(ApiTestSupport.setting(
                "productSpec.allowPersistentWrites", "PRODUCT_SPEC_ALLOW_PERSISTENT_WRITES", "false")),
                "Specification mutations are disabled unless explicitly enabled");
        String token = ApiTestSupport.loginFresh(base,
                ApiTestSupport.accountSetting("productSpec", "admin", "email", ApiTestSupport.defaultAccountEmail("admin")),
                ApiTestSupport.accountSetting("productSpec", "admin", "password", ""), "admin");
        Map<String, Object> body = Map.of("spec_name", "API test " + System.nanoTime(), "spec_value", "1.5", "spec_unit", "kg");
        String specId = null;
        try {
            Response created = ApiTestSupport.jsonRequest(base, token).body(body).post(LIST.formatted(productId));
            assertStatus(created, 201, "POST product spec");
            JsonNode createdBody = MAPPER.readTree(created.asString());
            specId = createdBody.path("id").asText();
            assertFalse(specId.isBlank(), "Create returned no spec id; " + ApiTestSupport.responseBody(created));
            assertSpec(createdBody, created, productId);

            Response fetched = ApiTestSupport.jsonRequest(base).get(LIST.formatted(productId) + "/" + specId);
            assertStatus(fetched, 200, "GET product spec by id");
            assertSpec(MAPPER.readTree(fetched.asString()), fetched, productId);

            Response updated = ApiTestSupport.jsonRequest(base, token).body(body).put(LIST.formatted(productId) + "/" + specId);
            assertStatus(updated, 200, "PUT product spec");
            assertTrue(MAPPER.readTree(updated.asString()).path("success").asBoolean(), "PUT success false; " + ApiTestSupport.responseBody(updated));
            Response deleted = ApiTestSupport.bearerRequest(base, token).delete(LIST.formatted(productId) + "/" + specId);
            assertStatus(deleted, 204, "DELETE product spec");
            assertTrue(deleted.asString().isEmpty(), "DELETE 204 had body; " + ApiTestSupport.responseBody(deleted));
            specId = null;
        } finally {
            if (specId != null) {
                Response cleanup = ApiTestSupport.bearerRequest(base, token).delete(LIST.formatted(productId) + "/" + specId);
                if (cleanup.statusCode() != 204 && cleanup.statusCode() != 404)
                    throw new AssertionError("Product spec cleanup failed; " + ApiTestSupport.responseBody(cleanup));
            }
        }
    }

    @Test
    void unknownSpecificationIds() {
        String path = LIST.formatted(productId) + "/" + ApiTestSupport.unknownId();
        assertStatus(ApiTestSupport.jsonRequest(base).get(path), 404, "GET unknown product spec");
    }

    private static void assertSpec(JsonNode spec, Response response, String expectedProductId) {
        for (String field : new String[]{"id", "product_id", "spec_name", "spec_value", "spec_unit"})
            assertTrue(spec.has(field), "Missing spec field " + field + "; " + ApiTestSupport.responseBody(response));
        assertEquals(expectedProductId, spec.path("product_id").asText(), "Wrong product_id; " + ApiTestSupport.responseBody(response));
        assertTrue(spec.path("id").isTextual() && spec.path("spec_name").isTextual() && spec.path("spec_value").isTextual(),
                "Expected string spec fields; " + ApiTestSupport.responseBody(response));
        assertTrue(spec.path("spec_unit").isTextual() || spec.path("spec_unit").isNull(),
                "spec_unit must be string or null; " + ApiTestSupport.responseBody(response));
    }

    private static void assertStatus(Response response, int expected, String description) {
        ApiTestSupport.assertStatus(response, expected, description);
    }
}
