package com.example.products;

import com.example.support.ApiTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import com.example.support.TestChecks;

import java.util.Map;

import static com.example.support.TestChecks.*;

public class ProductsApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static RequestSpecification base;
    private static JsonNode pageFixture;

    @BeforeClass
    static void configure() throws Exception {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "products");
        base = ApiTestSupport.baseRequest("products");
        Response response = ApiTestSupport.jsonRequest(base).get("/products?page=1");
        ApiTestSupport.assertStatus(response, 200, "GET /products?page=1 fixture");
        pageFixture = MAPPER.readTree(response.asString());
    }

    @Test
    void listFiltersSortsAndPagination() throws Exception {
        assertPage(ApiTestSupport.request(base).get("/products?page=1"));
        for (String sort : new String[]{"name,asc", "name,desc", "price,asc", "price,desc"})
            assertPage(ApiTestSupport.request(base).queryParam("sort", sort).get("/products"));
        JsonNode first = pageFixture.path("data").path(0);
        if (!first.isMissingNode()) {
            assertPage(ApiTestSupport.request(base).queryParam("by_brand", first.path("brand").path("id").asText()).get("/products"));
            assertPage(ApiTestSupport.request(base).queryParam("by_category", first.path("category").path("id").asText()).get("/products"));
        }
        assertPage(ApiTestSupport.request(base).queryParam("is_rental", "false").get("/products"));
        assertPage(ApiTestSupport.request(base).queryParam("between", "price,10,30").get("/products"));
        assertStatus(ApiTestSupport.request(base).get("/products/not-found/extra"), 404, "unknown products path");
        assertStatus(ApiTestSupport.jsonRequest(base).body(Map.of()).post("/products"), 422, "POST /products empty body");
    }

    @Test
    void queryProductsUsesJsonCriteria() throws Exception {
        Response response = ApiTestSupport.jsonRequest(base).body(Map.of("sort", "price,asc", "page", "1")).request("QUERY", "/products");
        assertPage(response);
        assertStatus(ApiTestSupport.request(base).contentType("text/plain").body("{}").request("QUERY", "/products"), 415, "QUERY /products text/plain");
    }

    @Test
    void productDetailsAndRelatedProducts() throws Exception {
        String id = pageFixture.path("data").path(0).path("id").asText();
        assertFalse(id.isBlank(), "Fixture product id missing; " + ApiTestSupport.responseBody(ApiTestSupport.jsonRequest(base).get("/products")));
        Response item = ApiTestSupport.jsonRequest(base).get("/products/" + id);
        assertStatus(item, 200, "GET product by id");
        assertProduct(MAPPER.readTree(item.asString()), item);
        Response related = ApiTestSupport.jsonRequest(base).get("/products/" + id + "/related");
        assertStatus(related, 200, "GET related products");
        assertTrue(MAPPER.readTree(related.asString()).isArray(), "Related response is not an array; " + ApiTestSupport.responseBody(related));
        assertStatus(ApiTestSupport.jsonRequest(base).get("/products/" + ApiTestSupport.unknownId()), 404, "GET unknown product");
        assertStatus(ApiTestSupport.request(base).post("/products/" + id), 405, "POST product details");
    }

    @Test
    void searchProducts() throws Exception {
        String q = pageFixture.path("data").path(0).path("name").asText();
        Response response = ApiTestSupport.request(base).queryParam("q", q).queryParam("page", 1).get("/products/search");
        assertPage(response);
        assertStatus(ApiTestSupport.request(base).get("/products/search/not-found"), 404, "unknown product search path");
        assertStatus(ApiTestSupport.request(base).post("/products/search"), 405, "POST /products/search");
    }

    @Test
    void querySearchProducts() throws Exception {
        String q = pageFixture.path("data").path(0).path("name").asText();
        Response response = ApiTestSupport.jsonRequest(base).body(Map.of("q", q, "page", "1")).request("QUERY", "/products/search");
        assertPage(response);
        assertStatus(ApiTestSupport.request(base).contentType("text/plain").body("{\"q\":\"x\"}").request("QUERY", "/products/search"), 415, "QUERY /products/search text/plain");
    }

    @Test
    void productWritesRequireExplicitOptIn() {
        TestChecks.assumeTrue(Boolean.parseBoolean(ApiTestSupport.setting(
                "products.allowPersistentWrites", "PRODUCTS_ALLOW_PERSISTENT_WRITES", "false")),
                "Product create/update/delete change shared catalog; enable products.allowPersistentWrites only on a disposable test stand");
    }

    @Test
    void createUpdatePatchAndDeleteProductWhenOptedIn() throws Exception {
        TestChecks.assumeTrue(Boolean.parseBoolean(ApiTestSupport.setting(
                "products.allowPersistentWrites", "PRODUCTS_ALLOW_PERSISTENT_WRITES", "false")),
                "Product mutations are disabled unless explicitly enabled");
        JsonNode fixture = pageFixture.path("data").path(0);
        String categoryId = fixture.path("category").path("id").asText();
        String brandId = fixture.path("brand").path("id").asText();
        String imageId = fixture.path("product_image").path("id").asText();
        Map<String, Object> payload = Map.of("name", "API test " + System.nanoTime(), "description", "Temporary API test product",
                "price", 9.99, "category_id", categoryId, "brand_id", brandId, "product_image_id", imageId,
                "is_location_offer", false, "is_rental", false, "co2_rating", "A");
        String token = ApiTestSupport.login(base,
                ApiTestSupport.accountSetting("products", "admin", "email", ApiTestSupport.defaultAccountEmail("admin")),
                ApiTestSupport.accountSetting("products", "admin", "password", ""), "admin");
        String createdId = null;
        try {
            Response created = ApiTestSupport.jsonRequest(base, token).body(payload).post("/products");
            assertStatus(created, 200, "POST /products");
            createdId = MAPPER.readTree(created.asString()).path("id").asText();
            assertFalse(createdId.isBlank(), "Create returned no id; " + ApiTestSupport.responseBody(created));
            Response put = ApiTestSupport.jsonRequest(base, token).body(payload).put("/products/" + createdId);
            assertStatus(put, 200, "PUT product");
            assertTrue(MAPPER.readTree(put.asString()).path("success").asBoolean(), "PUT success false; " + ApiTestSupport.responseBody(put));
            Response patch = ApiTestSupport.jsonRequest(base, token).body(Map.of("name", payload.get("name") + " patched")).patch("/products/" + createdId);
            assertStatus(patch, 200, "PATCH product");
            assertTrue(MAPPER.readTree(patch.asString()).path("success").asBoolean(), "PATCH success false; " + ApiTestSupport.responseBody(patch));
            Response deleted = ApiTestSupport.bearerRequest(base, token).delete("/products/" + createdId);
            assertStatus(deleted, 204, "DELETE product");
            assertTrue(deleted.asString().isEmpty(), "DELETE 204 returned a body; " + ApiTestSupport.responseBody(deleted));
            createdId = null;
        } finally {
            if (createdId != null) {
                Response cleanup = ApiTestSupport.bearerRequest(base, token).delete("/products/" + createdId);
                if (cleanup.statusCode() != 204 && cleanup.statusCode() != 404)
                    throw new AssertionError("Product cleanup failed; " + ApiTestSupport.responseBody(cleanup));
            }
        }
    }

    private static void assertPage(Response response) throws Exception {
        assertStatus(response, 200, "Expected paginated products response");
        JsonNode body = MAPPER.readTree(response.asString());
        for (String key : new String[]{"current_page", "data", "from", "last_page", "per_page", "to", "total"})
            assertTrue(body.has(key), "Missing page field " + key + "; " + ApiTestSupport.responseBody(response));
        assertTrue(body.path("data").isArray(), "data is not an array; " + ApiTestSupport.responseBody(response));
        for (JsonNode product : body.path("data")) assertProduct(product, response, false);
    }

    private static void assertProduct(JsonNode product, Response response) {
        assertProduct(product, response, true);
    }

    private static void assertProduct(JsonNode product, Response response, boolean detailed) {
        String body = ApiTestSupport.responseBody(response);
        for (String key : new String[]{"id", "name", "description", "price", "is_location_offer", "is_rental", "in_stock", "co2_rating", "is_eco_friendly", "brand", "category", "product_image"})
            assertTrue(product.has(key), "Missing product field " + key + "; " + body);
        for (String key : new String[]{"id", "name", "description"})
            assertTrue(product.path(key).isTextual(), "Product field " + key + " must be a string; " + body);
        JsonNode co2Rating = product.path("co2_rating");
        assertTrue(co2Rating.isNull() || (co2Rating.isTextual() && !co2Rating.asText().isBlank()),
                "Product field co2_rating must be null or a non-empty string; " + body);
        assertTrue(product.path("price").isNumber(), "Product price must be numeric; " + body);
        for (String key : new String[]{"is_location_offer", "is_rental", "in_stock", "is_eco_friendly"})
            assertTrue(product.path(key).isBoolean(), "Product field " + key + " must be boolean; " + body);
        assertObjectFields(product.path("brand"), new String[]{"id", "name"}, response, "brand");
        assertCategory(product.path("category"), response, detailed);
        assertObjectFields(product.path("product_image"), new String[]{"id", "by_name", "by_url", "source_name", "source_url", "file_name", "title"}, response, "product_image");
        for (String field : new String[]{"id", "by_name", "by_url", "source_name", "source_url", "file_name", "title"})
            assertTrue(product.path("product_image").path(field).isTextual(), "product_image." + field + " must be a string; " + body);
        for (String field : new String[]{"id", "name"})
            assertTrue(product.path("brand").path(field).isTextual(), "brand." + field + " must be a string; " + body);
    }

    private static void assertCategory(JsonNode category, Response response, boolean nested) {
        String body = ApiTestSupport.responseBody(response);
        for (String field : new String[]{"id", "name"})
            assertTrue(category.has(field), "Category missing " + field + "; " + body);
        for (String field : new String[]{"id", "name"})
            assertTrue(category.path(field).isTextual(), "Category " + field + " must be a string; " + body);
        if (category.has("slug")) assertTrue(category.path("slug").isTextual(), "Category slug must be a string; " + body);
        if (category.has("parent_id"))
            assertTrue(category.path("parent_id").isTextual() || category.path("parent_id").isNull(),
                    "Category parent_id must be string or null; " + body);
        if (category.has("sub_categories")) {
            assertTrue(category.path("sub_categories").isArray(), "Category sub_categories must be an array; " + body);
            category.path("sub_categories").forEach(child -> {
                assertTrue(child.isObject(), "Category sub_categories item must be an object; " + body);
                assertCategory(child, response, true);
            });
        }
    }

    private static void assertObjectFields(JsonNode value, String[] fields, Response response, String name) {
        assertTrue(value.isObject(), name + " must be an object; " + ApiTestSupport.responseBody(response));
        for (String field : fields)
            assertTrue(value.has(field), name + " missing " + field + "; " + ApiTestSupport.responseBody(response));
    }

    private static void assertStatus(Response response, int expected, String description) {
        ApiTestSupport.assertStatus(response, expected, description);
    }
}
