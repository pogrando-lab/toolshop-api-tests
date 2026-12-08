package com.example.brands;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.common.mapper.TypeRef;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import com.example.support.ApiTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrandsApiTest {
    private static final int SEARCH_RETRY_ATTEMPTS = 3;
    private static final long SEARCH_RETRY_DELAY_MILLIS = 200;
    private static final String DEFAULT_ADMIN_EMAIL = "admin@practicesoftwaretesting.com";
    private static final String DEFAULT_ADMIN_PASSWORD = "welcome01";
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private static RequestSpecification baseRequest;
    private static String adminToken;

    private final List<String> createdBrandIds = new ArrayList<>();

    @BeforeAll
    static void setUp() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "brands");

        baseRequest = ApiTestSupport.baseRequest().contentType(ContentType.JSON);

        String email = ApiTestSupport.accountSetting("brands", "admin", "email", DEFAULT_ADMIN_EMAIL);
        String password = ApiTestSupport.accountSetting("brands", "admin", "password", DEFAULT_ADMIN_PASSWORD);

        adminToken = given()
                .spec(baseRequest)
                .body(new LoginRequest(email, password))
                .post("/users/login")
                .then()
                .statusCode(200)
                .extract()
                .path("access_token");

        assertNotNull(adminToken, "Login response did not contain access_token");
        assertFalse(adminToken.isBlank(), "Login response returned an empty access_token");
    }

    @AfterEach
    void cleanUpBrands() {
        List<Executable> cleanup = new ArrayList<>();
        for (String brandId : createdBrandIds) {
            cleanup.add(() -> {
                Response response = given()
                        .spec(adminRequest())
                        .pathParam("brandId", brandId)
                        .delete("/brands/{brandId}")
                        .then()
                        .extract()
                        .response();
                assertTrue(response.statusCode() == 204 || response.statusCode() == 404,
                        "Cleanup DELETE /brands/" + brandId + " expected 204 or 404, got "
                                + response.statusCode() + "; response body: " + response.asString());
            });
        }
        try {
            assertAll("Brand cleanup", cleanup);
        } finally {
            createdBrandIds.clear();
        }
    }

    @Test
    void getBrandsReturnsNonEmptyListWithRequiredFields() {
        List<BrandResponse> brands = given()
                .spec(baseRequest)
                .get("/brands")
                .then()
                .statusCode(200)
                .extract()
                .as(new TypeRef<>() {
                });

        assertFalse(brands.isEmpty(), "Expected the public brands catalogue to contain brands");
        for (BrandResponse brand : brands) {
            assertAll(
                    () -> assertNotNull(brand.getId()),
                    () -> assertFalse(brand.getId().isBlank()),
                    () -> assertNotNull(brand.getName()),
                    () -> assertFalse(brand.getName().isBlank()),
                    () -> assertNotNull(brand.getSlug()),
                    () -> assertFalse(brand.getSlug().isBlank())
            );
        }
    }

    @Test
    void getUnknownRouteReturns404() {
        given()
                .spec(baseRequest)
                .get("/brands/unknown/extra")
                .then()
                .statusCode(404);
    }

    @Test
    void unsupportedMethodOnBrandsCollectionReturns405() {
        given()
                .spec(baseRequest)
                .delete("/brands")
                .then()
                .statusCode(405);
    }

    @Test
    void createBrandReturnsCreatedRepresentationAndCanBeDeleted() {
        BrandRequest request = uniqueBrand();

        BrandResponse created = createBrand(request);

        assertAll(
                () -> assertNotNull(created.getId()),
                () -> assertFalse(created.getId().isBlank()),
                () -> assertEquals(request.getName(), created.getName()),
                () -> assertEquals(request.getSlug(), created.getSlug())
        );
    }

    @Test
    void createBrandWithDuplicateSlugReturns409() {
        BrandResponse existing = createBrand(uniqueBrand());
        BrandRequest duplicate = new BrandRequest(uniqueName(), existing.getSlug());

        given()
                .spec(baseRequest)
                .body(duplicate)
                .post("/brands")
                .then()
                .statusCode(409);
    }

    @Test
    void createBrandWithEmptyOrMalformedBodyReturnsValidationError() {
        Response emptyBody = given()
                .spec(baseRequest)
                .body("")
                .post("/brands")
                .then()
                .extract()
                .response();
        assertStatus(emptyBody, 422, "POST /brands with an empty body");

        Response malformedBody = given()
                .spec(baseRequest)
                .body("{")
                .post("/brands")
                .then()
                .extract()
                .response();
        assertStatus(malformedBody, 422, "POST /brands with malformed JSON");
    }

    @Test
    void getBrandByIdReturnsMatchingBrand() {
        BrandResponse created = createBrand(uniqueBrand());

        BrandResponse actual = getBrand(created.getId(), 200);

        assertBrandMatches(created, actual);
    }

    @Test
    void getBrandWithUnknownIdReturns404() {
        given()
                .spec(baseRequest)
                .pathParam("brandId", "missing-" + UUID.randomUUID())
                .get("/brands/{brandId}")
                .then()
                .statusCode(404);
    }

    @Test
    void updateBrandReturnsSuccessAndPersistsChanges() {
        BrandResponse created = createBrand(uniqueBrand());
        BrandRequest replacement = uniqueBrand();

        given()
                .spec(baseRequest)
                .pathParam("brandId", created.getId())
                .body(replacement)
                .put("/brands/{brandId}")
                .then()
                .statusCode(200)
                .body("success", is(true));

        BrandResponse updated = getBrand(created.getId(), 200);
        assertEquals(replacement.getName(), updated.getName());
        assertEquals(replacement.getSlug(), updated.getSlug());
    }

    @Test
    void updateUnknownBrandReturns404() {
        given()
                .spec(baseRequest)
                .pathParam("brandId", "missing-" + UUID.randomUUID())
                .body(uniqueBrand())
                .put("/brands/{brandId}")
                .then()
                .statusCode(404);
    }

    @Test
    void updateBrandWithConflictingSlugReturns409() {
        BrandResponse target = createBrand(uniqueBrand());
        BrandResponse conflicting = createBrand(uniqueBrand());

        given()
                .spec(baseRequest)
                .pathParam("brandId", target.getId())
                .body(new BrandRequest(uniqueName(), conflicting.getSlug()))
                .put("/brands/{brandId}")
                .then()
                .statusCode(409);
    }

    @Test
    void patchBrandChangesOnlyProvidedFields() {
        BrandResponse created = createBrand(uniqueBrand());
        String updatedName = uniqueName();

        given()
                .spec(baseRequest)
                .pathParam("brandId", created.getId())
                .body(new BrandRequest(updatedName, null))
                .patch("/brands/{brandId}")
                .then()
                .statusCode(200)
                .body("success", is(true));

        BrandResponse updated = getBrand(created.getId(), 200);
        assertEquals(updatedName, updated.getName());
        assertEquals(created.getSlug(), updated.getSlug());
    }

    @Test
    void patchUnknownBrandReturns404() {
        given()
                .spec(baseRequest)
                .pathParam("brandId", "missing-" + UUID.randomUUID())
                .body(new BrandRequest(uniqueName(), null))
                .patch("/brands/{brandId}")
                .then()
                .statusCode(404);
    }

    @Test
    void patchBrandWithConflictingSlugReturns409() {
        BrandResponse target = createBrand(uniqueBrand());
        BrandResponse conflicting = createBrand(uniqueBrand());

        given()
                .spec(baseRequest)
                .pathParam("brandId", target.getId())
                .body(new BrandRequest(null, conflicting.getSlug()))
                .patch("/brands/{brandId}")
                .then()
                .statusCode(409);
    }

    @Test
    void deleteBrandReturns204AndSubsequentGetReturns404() {
        BrandResponse created = createBrand(uniqueBrand());

        given()
                .spec(adminRequest())
                .pathParam("brandId", created.getId())
                .delete("/brands/{brandId}")
                .then()
                .statusCode(204);

        createdBrandIds.remove(created.getId());

        given()
                .spec(baseRequest)
                .pathParam("brandId", created.getId())
                .get("/brands/{brandId}")
                .then()
                .statusCode(404);
    }

    @Test
    void deleteUnknownBrandReturns404() {
        given()
                .spec(adminRequest())
                .pathParam("brandId", "missing-" + UUID.randomUUID())
                .delete("/brands/{brandId}")
                .then()
                .statusCode(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void deleteBrandWithoutValidTokenReturns401(String tokenMode) {
        BrandResponse created = createBrand(uniqueBrand());
        RequestSpecification request = tokenMode.equals("missing")
                ? baseRequest
                : given().spec(baseRequest).header("Authorization", "Bearer invalid-token");

        given()
                .spec(request)
                .pathParam("brandId", created.getId())
                .delete("/brands/{brandId}")
                .then()
                .statusCode(401);
    }

    @Test
    void searchByNameReturnsMatchingBrands() {
        BrandResponse created = createBrand(uniqueBrand());
        String query = created.getName().substring(0, Math.min(12, created.getName().length()));

        Response response = searchUntilBrandFound(
                () -> searchBrandsByQuery(query), created.getId(), "GET /brands/search?q=" + query);
        List<BrandResponse> results = response.as(new TypeRef<>() {
        });

        assertTrue(containsBrand(results, created.getId()),
                "GET /brands/search?q=" + query + " omitted created brand " + created.getId()
                        + "; result ids=" + brandIds(results) + "; response body: " + response.asString());
    }

    @Test
    void searchWithEmptyMissingAndUnknownQueryIsHandled() {
        Response emptyQueryResponse = searchBrandsByQuery("");
        assertStatus(emptyQueryResponse, 200, "GET /brands/search with empty q");
        List<BrandResponse> emptyQueryResults = emptyQueryResponse.as(new TypeRef<>() {
        });
        assertNotNull(emptyQueryResults,
                "GET /brands/search with empty q returned no list; HTTP "
                        + emptyQueryResponse.statusCode() + "; response body: " + emptyQueryResponse.asString());
        assertFalse(emptyQueryResults.isEmpty(),
                "GET /brands/search with empty q returned no brands; HTTP "
                        + emptyQueryResponse.statusCode() + "; response body: " + emptyQueryResponse.asString());
        assertBrandFieldsAreValid(emptyQueryResults, emptyQueryResponse, "GET /brands/search with empty q");

        Response missingQueryResponse = given()
                .spec(baseRequest)
                .get("/brands/search")
                .then()
                .extract()
                .response();
        assertStatus(missingQueryResponse, 422, "GET /brands/search without required q");

        String unknownQuery = "no-brand-" + UUID.randomUUID();
        Response noMatchesResponse = searchBrandsByQuery(unknownQuery);
        assertStatus(noMatchesResponse, 200, "GET /brands/search?q=" + unknownQuery);
        List<BrandResponse> noMatches = noMatchesResponse.as(new TypeRef<>() {
        });

        assertNotNull(noMatches,
                "Unknown brand query returned no list; HTTP "
                        + noMatchesResponse.statusCode() + "; response body: " + noMatchesResponse.asString());
        assertTrue(noMatches.isEmpty(),
                "Unknown brand query returned results; response body: " + noMatchesResponse.asString());
    }

    @Test
    void searchByQueryJsonBodyReturnsMatchingBrands() {
        BrandResponse created = createBrand(uniqueBrand());
        String query = created.getName().substring(0, Math.min(12, created.getName().length()));

        Response response = searchUntilBrandFound(
                () -> searchBrandsByBody(query), created.getId(), "QUERY /brands/search with q=" + query);
        List<BrandResponse> results = response.as(new TypeRef<>() {
        });

        assertTrue(containsBrand(results, created.getId()),
                "QUERY /brands/search with q=" + query + " omitted created brand " + created.getId()
                        + "; result ids=" + brandIds(results) + "; response body: " + response.asString());
    }

    @Test
    void searchWithQueryAndNonJsonContentTypeReturns415() {
        Response response = given()
                .spec(baseRequest)
                .contentType("text/plain")
                .body("{\"q\":\"brand\"}")
                .request("QUERY", "/brands/search")
                .then()
                .extract()
                .response();
        assertStatus(response, 415, "QUERY /brands/search with text/plain");
    }

    private static RequestSpecification adminRequest() {
        return given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + adminToken);
    }

    private BrandResponse createBrand(BrandRequest request) {
        BrandResponse created = given()
                .spec(baseRequest)
                .body(request)
                .post("/brands")
                .then()
                .statusCode(201)
                .extract()
                .as(BrandResponse.class);

        assertNotNull(created.getId(), "Create response did not contain a brand id");
        createdBrandIds.add(created.getId());
        return created;
    }

    private static BrandResponse getBrand(String id, int expectedStatus) {
        return given()
                .spec(baseRequest)
                .pathParam("brandId", id)
                .get("/brands/{brandId}")
                .then()
                .statusCode(expectedStatus)
                .extract()
                .as(BrandResponse.class);
    }

    private static Response searchBrandsByQuery(String query) {
        return given()
                .spec(baseRequest)
                .queryParam("q", query)
                .get("/brands/search")
                .then()
                .extract()
                .response();
    }

    private static Response searchBrandsByBody(String query) {
        return given()
                .spec(baseRequest)
                .body(new SearchRequest(query))
                .request("QUERY", "/brands/search")
                .then()
                .extract()
                .response();
    }

    private static Response searchUntilBrandFound(
            Supplier<Response> search,
            String brandId,
            String description
    ) {
        Response response = null;
        for (int attempt = 1; attempt <= SEARCH_RETRY_ATTEMPTS; attempt++) {
            response = search.get();
            assertStatus(response, 200, description + " (attempt " + attempt + ")");

            List<BrandResponse> results = response.as(new TypeRef<>() {
            });
            assertNotNull(results, description + " returned no list; HTTP "
                    + response.statusCode() + "; response body: " + response.asString());
            if (containsBrand(results, brandId)) {
                return response;
            }
            if (attempt < SEARCH_RETRY_ATTEMPTS) {
                try {
                    Thread.sleep(SEARCH_RETRY_DELAY_MILLIS);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(description + " retry was interrupted", exception);
                }
            }
        }
        return response;
    }

    private static void assertBrandFieldsAreValid(
            List<BrandResponse> brands,
            Response response,
            String description
    ) {
        String details = description + "; HTTP " + response.statusCode()
                + "; response body: " + response.asString();
        for (BrandResponse brand : brands) {
            assertNotNull(brand, details);
            if (brand == null) {
                continue;
            }
            assertAll(description,
                    () -> assertTrue(brand.getId() != null && !brand.getId().isBlank(),
                            "Missing or blank id; " + details),
                    () -> assertTrue(brand.getName() != null && !brand.getName().isBlank(),
                            "Missing or blank name; " + details),
                    () -> assertTrue(brand.getSlug() != null && !brand.getSlug().isBlank(),
                            "Missing or blank slug; " + details));
        }
    }

    private static boolean containsBrand(List<BrandResponse> brands, String id) {
        return brands.stream().anyMatch(brand -> id.equals(brand.getId()));
    }

    private static List<String> brandIds(List<BrandResponse> brands) {
        return brands.stream().map(BrandResponse::getId).toList();
    }

    private static void assertStatus(Response response, int expectedStatus, String description) {
        assertEquals(expectedStatus, response.statusCode(),
                description + " expected HTTP " + expectedStatus + " but got "
                        + response.statusCode() + "; response body: " + response.asString());
    }

    private static void assertBrandMatches(BrandResponse expected, BrandResponse actual) {
        assertAll(
                () -> assertEquals(expected.getId(), actual.getId()),
                () -> assertEquals(expected.getName(), actual.getName()),
                () -> assertEquals(expected.getSlug(), actual.getSlug())
        );
    }

    private static BrandRequest uniqueBrand() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return new BrandRequest("Brand-" + suffix, "brand-" + suffix);
    }

    private static String uniqueName() {
        return uniqueBrand().getName();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class LoginRequest {
        private final String email;
        private final String password;

        private LoginRequest(String email, String password) {
            this.email = email;
            this.password = password;
        }

        public String getEmail() {
            return email;
        }

        public String getPassword() {
            return password;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class SearchRequest {
        private final String q;

        private SearchRequest(String q) {
            this.q = q;
        }

        @JsonProperty("q")
        public String getQ() {
            return q;
        }
    }
}
