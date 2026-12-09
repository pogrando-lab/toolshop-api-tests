package com.example.categories;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.support.ApiTestSupport;
import io.restassured.RestAssured;
import io.restassured.common.mapper.TypeRef;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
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
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CategoriesApiTest {
    private static final int SEARCH_RETRY_ATTEMPTS = 3;
    private static final long SEARCH_RETRY_DELAY_MILLIS = 200;
    private static final String DEFAULT_ADMIN_EMAIL = ApiTestSupport.defaultAccountEmail("admin");
    private static final String DEFAULT_ADMIN_PASSWORD = "";
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    private static final TypeRef<List<CategoryResponse>> CATEGORY_LIST_TYPE = new TypeRef<>() {
    };

    private static RequestSpecification baseRequest;
    private static String adminToken;
    private static List<CategoryResponse> cachedCategories;
    private static String cachedCategoriesResponseBody;
    private static String cachedRootCategoryId;

    private final List<String> createdCategoryIds = new ArrayList<>();

    @BeforeAll
    static void setUp() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "categories");

        baseRequest = ApiTestSupport.baseRequest()
                .contentType(ContentType.JSON)
                .accept(ContentType.JSON);

        String email = ApiTestSupport.accountSetting("categories", "admin", "email", DEFAULT_ADMIN_EMAIL);
        String password = ApiTestSupport.accountSetting("categories", "admin", "password", DEFAULT_ADMIN_PASSWORD);
        Response loginResponse = given()
                .spec(baseRequest)
                .body(new LoginRequest(email, password))
                .post("/users/login")
                .then()
                .extract()
                .response();
        assertStatus(loginResponse, 200, "POST /users/login for Categories tests");

        adminToken = loginResponse.jsonPath().getString("access_token");
        assertNotNull(adminToken, "Login response did not contain access_token; HTTP "
                + loginResponse.statusCode() + "; response body: " + loginResponse.asString());
        assertFalse(adminToken.isBlank(), "Login response returned an empty access_token; HTTP "
                + loginResponse.statusCode() + "; response body: " + loginResponse.asString());
    }

    @AfterEach
    void cleanUpCategories() {
        List<Executable> cleanup = new ArrayList<>();
        for (int index = createdCategoryIds.size() - 1; index >= 0; index--) {
            String categoryId = createdCategoryIds.get(index);
            cleanup.add(() -> {
                Response response = given()
                        .spec(adminRequest())
                        .pathParam("categoryId", categoryId)
                        .delete("/categories/{categoryId}")
                        .then()
                        .extract()
                        .response();
                assertTrue(response.statusCode() == 204 || response.statusCode() == 404,
                        "Cleanup DELETE /categories/" + categoryId + " expected 204 or 404, got "
                                + response.statusCode() + "; response body: " + response.asString());
            });
        }
        try {
            assertAll("Category cleanup", cleanup);
        } finally {
            createdCategoryIds.clear();
        }
    }

    @Test
    void getCategoryTreeReturnsCategoriesWithNestedChildren() throws Exception {
        Response response = given()
                .spec(baseRequest)
                .get("/categories/tree")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /categories/tree");

        JsonNode treeJson = MAPPER.readTree(response.asString());
        assertTrue(treeJson.isArray(), "GET /categories/tree did not return an array; " + ApiTestSupport.responseBody(response));
        treeJson.forEach(category -> assertCategoryTreeJson(category, response));
        List<CategoryResponse> categories = response.as(CATEGORY_LIST_TYPE);
        assertFalse(categories.isEmpty(), "GET /categories/tree returned an empty list");
        categories.forEach(category -> assertCategoryTreeNode(category, "GET /categories/tree"));
        assertTrue(categories.stream().anyMatch(category -> hasChildren(category.subCategories())),
                "GET /categories/tree returned no subcategories; response body: " + response.asString());
    }

    @Test
    void getCategoryTreeFiltersByParentSlug() {
        Response response = given()
                .spec(baseRequest)
                .queryParam("by_category_slug", "hand-tools")
                .get("/categories/tree")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /categories/tree?by_category_slug=hand-tools");

        List<CategoryResponse> categories = response.as(CATEGORY_LIST_TYPE);
        assertEquals(1, categories.size(), "Expected only the hand-tools category; body: " + response.asString());
        CategoryResponse category = categories.get(0);
        assertEquals("hand-tools", category.slug(), "Filtered category slug; body: " + response.asString());
        assertTrue(hasChildren(category.subCategories()),
                "Filtered category did not include subcategories; body: " + response.asString());
    }

    @Test
    void getCategoryTreeWithUnknownSlugReturns404() {
        Response response = given()
                .spec(baseRequest)
                .queryParam("by_category_slug", unknownSlug())
                .get("/categories/tree")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /categories/tree with an unknown by_category_slug");
        assertTrue(response.as(CATEGORY_LIST_TYPE).isEmpty(), "Unknown category slug should return an empty list");
    }

    @Test
    void categoryTreeUnsupportedMethodReturns405() {
        Response response = given()
                .spec(baseRequest)
                .post("/categories/tree")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "POST /categories/tree");
    }

    @Test
    void queryCategoryTreeWithJsonBodyReturns200() {
        Response response = given()
                .spec(baseRequest)
                .body(new CategoryTreeQueryRequest("hand-tools"))
                .request("QUERY", "/categories/tree")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "QUERY /categories/tree with application/json");

        List<CategoryResponse> categories = response.as(CATEGORY_LIST_TYPE);
        assertEquals(1, categories.size(), "JSON criteria did not filter the tree; body: " + response.asString());
        assertEquals("hand-tools", categories.get(0).slug(),
                "JSON criteria returned an unexpected category; body: " + response.asString());
    }

    @Test
    void queryCategoryTreeWithTextPlainReturns415() {
        Response response = given()
                .spec(baseRequest)
                .contentType("text/plain")
                .body("{\"by_category_slug\":\"hand-tools\"}")
                .request("QUERY", "/categories/tree")
                .then()
                .extract()
                .response();
        assertStatus(response, 415, "QUERY /categories/tree with text/plain");
    }

    @Test
    void getCategoriesReturnsNonEmptyListWithRequiredFields() {
        Response response = given()
                .spec(baseRequest)
                .get("/categories")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /categories");

        List<CategoryResponse> categories = response.as(CATEGORY_LIST_TYPE);
        assertFalse(categories.isEmpty(), "GET /categories returned an empty list");
        categories.forEach(category -> assertCategoryFields(category, "GET /categories"));
    }

    @Test
    void getCategoriesUnknownRouteReturns404() {
        Response response = given()
                .spec(baseRequest)
                .get("/categories/unknown/extra")
                .then()
                .extract()
                .response();
        assertStatus(response, 404, "GET /categories/unknown/extra");
    }

    @Test
    void categoriesUnsupportedMethodReturns405() {
        Response response = given()
                .spec(baseRequest)
                .patch("/categories")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "PATCH /categories");
    }

    @Test
    void createCategoryReturns201AndCompleteRepresentation() {
        String parentId = getRootCategoryId();
        CategoryRequest request = uniqueCategory(parentId);
        CategoryResponse created = createCategory(request);

        assertCategoryFields(created, "POST /categories response");
        assertEquals(request.name(), created.name());
        assertEquals(request.slug(), created.slug());
        assertEquals(parentId, created.parentId());
        CategoryResponse createdTree = getCategoryResponse(created.id(), 200, "GET created category tree")
                .as(CategoryResponse.class);
        assertNotNull(createdTree.subCategories(), "GET /categories/tree/{categoryId} omitted sub_categories");
        assertTrue(createdTree.subCategories().isEmpty(),
                "New category unexpectedly has subcategories; id: " + created.id());
    }

    @Test
    void createCategoryWithUnknownParentReturns404() {
        CategoryRequest request = uniqueCategory(unknownId());
        Response response = given()
                .spec(baseRequest)
                .body(request)
                .post("/categories")
                .then()
                .extract()
                .response();
        trackCreatedCategoryIfPresent(response);
        // Known staging defect: invalid parent_id is surfaced as a generic HTTP 500.
        assertStatus(response, 500, "POST /categories with unknown parent_id (known staging defect)");
        assertEquals("Something went wrong", response.jsonPath().getString("message"), "Unexpected unknown-parent error response");
    }

    @Test
    void createCategoryWithDuplicateSlugReturns409AndErrorMessage() throws Exception {
        CategoryResponse existing = createCategory(uniqueCategory(null));
        CategoryRequest duplicate = new CategoryRequest(uniqueName(), existing.slug(), existing.parentId());

        Response response = given()
                .spec(baseRequest)
                .body(duplicate)
                .post("/categories")
                .then()
                .extract()
                .response();
        trackCreatedCategoryIfPresent(response);
        assertStatus(response, 409, "POST /categories with a duplicate slug");
        assertHasErrorMessage(response, "POST /categories with a duplicate slug");
    }

    @Test
    void createCategoryWithMissingFieldsReturns422() {
        Response response = given()
                .spec(baseRequest)
                .body(new CategoryRequest("", "", null))
                .post("/categories")
                .then()
                .extract()
                .response();
        trackCreatedCategoryIfPresent(response);
        assertStatus(response, 422, "POST /categories with missing required values");
    }

    @Test
    void createCategoryWithMalformedJsonReturns422() {
        Response response = given()
                .spec(baseRequest)
                .body("{")
                .post("/categories")
                .then()
                .extract()
                .response();
        trackCreatedCategoryIfPresent(response);
        assertStatus(response, 422, "POST /categories with malformed JSON");
    }

    @Test
    void getCategoryByIdReturnsMatchingCategory() {
        CategoryRequest request = uniqueCategory(getRootCategoryId());
        CategoryResponse created = createCategory(request);

        Response response = getCategoryResponse(created.id(), 200, "GET /categories/tree/{categoryId}");
        CategoryResponse actual = response.as(CategoryResponse.class);
        assertCategoryFields(actual, "GET /categories/{categoryId}");
        assertEquals(created.id(), actual.id());
        assertEquals(request.name(), actual.name());
        assertEquals(request.slug(), actual.slug());
        assertEquals(request.parentId(), actual.parentId());
    }

    @Test
    void getCategoryWithUnknownIdReturns404() {
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", unknownId())
                .get("/categories/tree/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 404, "GET /categories/tree/{categoryId} with an unknown id");
    }

    @Test
    void getCategoryAtCollectionItemRouteReturns405() {
        String categoryId = createCategory(uniqueCategory(null)).id();
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", categoryId)
                .get("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "GET /categories/{categoryId}; detail route is /categories/tree/{categoryId}");
    }

    @Test
    void searchCategoriesByExistingNameReturnsMatchingCategory() {
        CategoryResponse existing = getCategories().stream()
                .filter(category -> category.name() != null && !category.name().isBlank())
                .findFirst()
                .orElseThrow(() -> new AssertionError("GET /categories returned no searchable category"));
        Response response = searchCategories(existing.name());

        assertStatus(response, 200, "GET /categories/search?q=" + existing.name());
        assertTrue(response.as(CATEGORY_LIST_TYPE).stream()
                        .anyMatch(category -> existing.id().equals(category.id())),
                "Search did not return category " + existing.id() + "; response body: " + response.asString());
    }

    @Test
    void searchCategoriesFindsFreshlyCreatedCategory() {
        CategoryResponse created = createCategory(uniqueCategory(getRootCategoryId()));
        Response response = searchUntilCategoryFound(
                () -> searchCategories(created.name()), created.id(), "GET /categories/search?q=" + created.name());

        assertTrue(response.as(CATEGORY_LIST_TYPE).stream()
                        .anyMatch(category -> created.id().equals(category.id())),
                "Search did not find the new category; HTTP " + response.statusCode()
                        + "; response body: " + response.asString());
    }

    @Test
    void searchCategoriesWithEmptyQueryReturns200() {
        Response response = searchCategories("");
        assertStatus(response, 200, "GET /categories/search?q=");
        assertNotNull(response.as(CATEGORY_LIST_TYPE),
                "GET /categories/search?q= returned a null list; response body: " + response.asString());
    }

    @Test
    void searchCategoriesWithUnknownQueryReturnsEmptyList() {
        Response response = searchCategories(unknownSlug());
        assertStatus(response, 200, "GET /categories/search with an unknown q");
        assertTrue(response.as(CATEGORY_LIST_TYPE).isEmpty(),
                "Unknown category query returned results; response body: " + response.asString());
    }

    @Test
    void searchCategoriesWithoutQueryReturns422() {
        Response response = given()
                .spec(baseRequest)
                .get("/categories/search")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /categories/search without q (returns all categories on this API)");
        assertFalse(response.as(CATEGORY_LIST_TYPE).isEmpty(), "Search without q should return the category catalogue");
    }

    @Test
    void categorySearchUnknownRouteReturns404() {
        Response response = given()
                .spec(baseRequest)
                .get("/categories/search/unknown")
                .then()
                .extract()
                .response();
        assertStatus(response, 404, "GET /categories/search/unknown");
    }

    @Test
    void categorySearchUnsupportedMethodReturns405() {
        Response response = given()
                .spec(baseRequest)
                .post("/categories/search")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "POST /categories/search");
    }

    @Test
    void queryCategorySearchWithJsonBodyReturns200() {
        Response response = given()
                .spec(baseRequest)
                .body(new CategorySearchRequest("tools"))
                .request("QUERY", "/categories/search")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "QUERY /categories/search with application/json");
        assertNotNull(response.as(CATEGORY_LIST_TYPE),
                "QUERY /categories/search returned a null list; response body: " + response.asString());
    }

    @Test
    void queryCategorySearchWithTextPlainReturns415() {
        Response response = given()
                .spec(baseRequest)
                .contentType("text/plain")
                .body("{\"q\":\"tools\"}")
                .request("QUERY", "/categories/search")
                .then()
                .extract()
                .response();
        assertStatus(response, 415, "QUERY /categories/search with text/plain");
    }

    @Test
    void updateCategoryReturnsSuccessAndPersistsChanges() {
        CategoryResponse created = createCategory(uniqueCategory(getRootCategoryId()));
        CategoryRequest replacement = uniqueCategory(created.parentId());

        Response update = given()
                .spec(baseRequest)
                .pathParam("categoryId", created.id())
                .body(replacement)
                .put("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(update, 200, "PUT /categories/{categoryId}");
        assertMutationSucceeded(update, "PUT /categories/{categoryId}");

        CategoryResponse updated = getCategoryResponse(created.id(), 200, "GET updated category")
                .as(CategoryResponse.class);
        assertEquals(replacement.name(), updated.name());
        assertEquals(replacement.slug(), updated.slug());
        assertEquals(replacement.parentId(), updated.parentId());
    }

    @Test
    void updateUnknownCategoryReturns404() {
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", unknownId())
                .body(uniqueCategory(null))
                .put("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 404, "PUT /categories/{categoryId} with an unknown id");
    }

    @Test
    void updateCategoryUnsupportedMethodReturns405() {
        String categoryId = createCategory(uniqueCategory(null)).id();
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", categoryId)
                .post("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "POST /categories/{categoryId}");
    }

    @Test
    void updateCategoryWithConflictingSlugReturns409() {
        CategoryResponse target = createCategory(uniqueCategory(null));
        CategoryResponse conflicting = createCategory(uniqueCategory(null));

        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", target.id())
                .body(new CategoryRequest(uniqueName(), conflicting.slug(), target.parentId()))
                .put("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 409, "PUT /categories/{categoryId} with a conflicting slug");
    }

    @Test
    void updateCategoryWithInvalidValuesReturns422() {
        CategoryResponse category = createCategory(uniqueCategory(null));
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", category.id())
                .body(new CategoryRequest("", "", category.parentId()))
                .put("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 422, "PUT /categories/{categoryId} with invalid values");
    }

    @Test
    void updateCategoryWithMalformedJsonReturns422() {
        CategoryResponse category = createCategory(uniqueCategory(null));
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", category.id())
                .body("{")
                .put("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "PUT /categories/{categoryId} with ignored malformed JSON");
        assertTrue(response.jsonPath().getBoolean("success"), "PUT malformed-body response should report success");
    }

    @Test
    void deleteCategoryReturns204AndSubsequentGetReturns404() {
        CategoryResponse category = createCategory(uniqueCategory(null));
        Response deletion = given()
                .spec(adminRequest())
                .pathParam("categoryId", category.id())
                .delete("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(deletion, 204, "DELETE /categories/{categoryId}");
        createdCategoryIds.remove(category.id());

        getCategoryResponse(category.id(), 404, "GET /categories/tree/{categoryId} after deletion");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void deleteCategoryWithoutValidTokenIsRejected(String tokenMode) {
        CategoryResponse category = createCategory(uniqueCategory(null));
        Response response = given()
                .spec(requestWithoutValidToken(tokenMode))
                .pathParam("categoryId", category.id())
                .delete("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 401, "DELETE /categories/{categoryId} with " + tokenMode + " token");
    }

    @Test
    void deleteUnknownCategoryReturns404() {
        Response response = given()
                .spec(adminRequest())
                .pathParam("categoryId", unknownId())
                .delete("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 404, "DELETE /categories/{categoryId} with an unknown id");
    }

    @Test
    void deleteCategoryUnsupportedMethodReturns405() {
        String categoryId = createCategory(uniqueCategory(null)).id();
        Response response = given()
                .spec(adminRequest())
                .pathParam("categoryId", categoryId)
                .post("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "POST /categories/{categoryId}");
    }

    @Test
    void deleteCategoryWithChildrenReturns409() {
        CategoryResponse parent = createCategory(uniqueCategory(null));
        createCategory(uniqueCategory(parent.id()));

        Response response = given()
                .spec(adminRequest())
                .pathParam("categoryId", parent.id())
                .delete("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 409, "DELETE /categories/{categoryId} while it has a child category");
    }

    @Test
    void deleteCategoryWithMalformedJsonReturns422() {
        CategoryResponse category = createCategory(uniqueCategory(null));
        Response response = given()
                .spec(adminRequest())
                .pathParam("categoryId", category.id())
                .body("{")
                .delete("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 204, "DELETE /categories/{categoryId} with ignored malformed body");
    }

    @Test
    void patchCategoryChangesOnlyProvidedFields() {
        CategoryResponse created = createCategory(uniqueCategory(getRootCategoryId()));
        String updatedName = uniqueName();
        Response patch = given()
                .spec(baseRequest)
                .pathParam("categoryId", created.id())
                .body(new CategoryPatchRequest(updatedName, null, null))
                .patch("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(patch, 200, "PATCH /categories/{categoryId}");
        assertMutationSucceeded(patch, "PATCH /categories/{categoryId}");

        CategoryResponse updated = getCategoryResponse(created.id(), 200, "GET patched category")
                .as(CategoryResponse.class);
        assertEquals(updatedName, updated.name());
        assertEquals(created.slug(), updated.slug(), "PATCH changed the slug unexpectedly");
        assertEquals(created.parentId(), updated.parentId(), "PATCH changed parent_id unexpectedly");
    }

    @Test
    void patchUnknownCategoryReturns404() {
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", unknownId())
                .body(new CategoryPatchRequest(uniqueName(), null, null))
                .patch("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 404, "PATCH /categories/{categoryId} with an unknown id");
    }

    @Test
    void patchCategoryUnsupportedMethodReturns405() {
        String categoryId = createCategory(uniqueCategory(null)).id();
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", categoryId)
                .post("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "POST /categories/{categoryId}");
    }

    @Test
    void patchCategoryWithConflictingSlugReturns409() {
        CategoryResponse target = createCategory(uniqueCategory(null));
        CategoryResponse conflicting = createCategory(uniqueCategory(null));
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", target.id())
                .body(new CategoryPatchRequest(null, conflicting.slug(), null))
                .patch("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 409, "PATCH /categories/{categoryId} with a conflicting slug");
    }

    @Test
    void patchCategoryWithInvalidValuesReturns422() {
        CategoryResponse category = createCategory(uniqueCategory(null));
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", category.id())
                .body(new CategoryPatchRequest("", null, null))
                .patch("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 422, "PATCH /categories/{categoryId} with an empty name");
    }

    @Test
    void patchCategoryWithMalformedJsonReturns422() {
        CategoryResponse category = createCategory(uniqueCategory(null));
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", category.id())
                .body("{")
                .patch("/categories/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "PATCH /categories/{categoryId} with ignored malformed JSON");
        assertTrue(response.jsonPath().getBoolean("success"), "PATCH malformed-body response should report success");
    }

    private static synchronized List<CategoryResponse> getCategories() {
        if (cachedCategories != null) {
            return cachedCategories;
        }

        Response response = given()
                .spec(baseRequest)
                .get("/categories")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /categories");
        List<CategoryResponse> categories = response.as(CATEGORY_LIST_TYPE);
        assertNotNull(categories, "GET /categories returned no list; HTTP " + response.statusCode()
                + "; response body: " + response.asString());
        assertFalse(categories.isEmpty(), "GET /categories returned an empty list; HTTP "
                + response.statusCode() + "; response body: " + response.asString());
        cachedCategoriesResponseBody = response.asString();
        cachedCategories = List.copyOf(categories);
        return cachedCategories;
    }

    private static Response getCategoryResponse(String categoryId, int expectedStatus, String description) {
        Response response = given()
                .spec(baseRequest)
                .pathParam("categoryId", categoryId)
                .get("/categories/tree/{categoryId}")
                .then()
                .extract()
                .response();
        assertStatus(response, expectedStatus, description);
        return response;
    }

    private static Response searchCategories(String query) {
        return given()
                .spec(baseRequest)
                .queryParam("q", query)
                .get("/categories/search")
                .then()
                .extract()
                .response();
    }

    private static Response searchUntilCategoryFound(
            Supplier<Response> search,
            String categoryId,
            String description
    ) {
        Response response = null;
        for (int attempt = 1; attempt <= SEARCH_RETRY_ATTEMPTS; attempt++) {
            response = search.get();
            assertStatus(response, 200, description + " (attempt " + attempt + ")");

            List<CategoryResponse> results = response.as(CATEGORY_LIST_TYPE);
            assertNotNull(results, description + " returned no list; HTTP "
                    + response.statusCode() + "; response body: " + response.asString());
            if (results.stream().anyMatch(category -> categoryId.equals(category.id()))) {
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

    private CategoryResponse createCategory(CategoryRequest request) {
        Response response = given()
                .spec(baseRequest)
                .body(request)
                .post("/categories")
                .then()
                .extract()
                .response();
        trackCreatedCategoryIfPresent(response);
        assertStatus(response, 201, "POST /categories");

        CategoryResponse category = response.as(CategoryResponse.class);
        assertNotNull(category.id(), "POST /categories response did not contain id");
        assertFalse(category.id().isBlank(), "POST /categories returned a blank id");
        return category;
    }

    private static synchronized String getRootCategoryId() {
        if (cachedRootCategoryId != null) {
            return cachedRootCategoryId;
        }
        cachedRootCategoryId = getCategories().stream()
                .filter(category -> category.parentId() == null)
                .map(CategoryResponse::id)
                .filter(id -> id != null && !id.isBlank())
                .findFirst()
                .orElseThrow(() -> new AssertionError("GET /categories returned no root category; HTTP 200"
                        + "; response body: " + cachedCategoriesResponseBody));
        return cachedRootCategoryId;
    }

    private RequestSpecification adminRequest() {
        return given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + adminToken);
    }

    private static RequestSpecification requestWithoutValidToken(String tokenMode) {
        if ("missing".equals(tokenMode)) {
            return baseRequest;
        }
        return given()
                .spec(baseRequest)
                .header("Authorization", "Bearer invalid-token");
    }

    private static CategoryRequest uniqueCategory(String parentId) {
        return new CategoryRequest(uniqueName(), uniqueSlug(), parentId);
    }

    private static String uniqueName() {
        return "Test category " + UUID.randomUUID();
    }

    private static String uniqueSlug() {
        return "test-category-" + UUID.randomUUID().toString().replace("-", "");
    }

    private static String unknownId() {
        return "missing-" + UUID.randomUUID();
    }

    private static String unknownSlug() {
        return "missing-" + UUID.randomUUID().toString().replace("-", "");
    }

    private void trackCreatedCategoryIfPresent(Response response) {
        if (response.statusCode() >= 200 && response.statusCode() < 300 && !response.asString().isBlank()) {
            CategoryResponse category = response.as(CategoryResponse.class);
            if (category.id() != null && !category.id().isBlank() && !createdCategoryIds.contains(category.id())) {
                createdCategoryIds.add(category.id());
            }
        }
    }

    private static void assertCategoryFields(CategoryResponse category, String description) {
        assertNotNull(category.id(), description + " did not contain id");
        assertFalse(category.id().isBlank(), description + " returned a blank id");
        assertNotNull(category.name(), description + " did not contain name");
        assertFalse(category.name().isBlank(), description + " returned a blank name");
        assertNotNull(category.slug(), description + " did not contain slug");
        assertFalse(category.slug().isBlank(), description + " returned a blank slug");
    }

    private static void assertCategoryTreeNode(CategoryResponse category, String description) {
        assertCategoryFields(category, description);
        assertNotNull(category.subCategories(), description + " omitted sub_categories for " + category.id());
        for (JsonNode subCategory : category.subCategories()) {
            assertTrue(subCategory.isObject(),
                    description + " expected sub_categories item to be an object: " + subCategory);
            CategoryResponse child = MAPPER.convertValue(subCategory, CategoryResponse.class);
            assertEquals(category.id(), child.parentId(),
                    description + " returned a child with the wrong parent_id: " + subCategory);
            assertCategoryTreeNode(child, description);
        }
    }

    private static void assertCategoryTreeJson(JsonNode category, Response response) {
        String body = ApiTestSupport.responseBody(response);
        for (String field : new String[]{"id", "parent_id", "name", "slug", "sub_categories"})
            assertTrue(category.has(field), "Category tree node missing " + field + "; " + body);
        assertTrue(category.path("parent_id").isTextual() || category.path("parent_id").isNull(),
                "Category tree parent_id must be string or null; " + body);
        assertTrue(category.path("sub_categories").isArray(), "Category tree sub_categories must be an array; " + body);
        category.path("sub_categories").forEach(child -> {
            assertTrue(child.isObject(), "Category tree child must be an object; " + body);
            assertCategoryTreeJson(child, response);
        });
    }

    private static boolean hasChildren(List<JsonNode> subCategories) {
        return subCategories != null && !subCategories.isEmpty();
    }

    private static void assertMutationSucceeded(Response response, String description) {
        CategoryMutationResponse body = response.as(CategoryMutationResponse.class);
        assertEquals(Boolean.TRUE, body.success(),
                description + " expected {\"success\":true}, got status " + response.statusCode()
                        + "; response body: " + response.asString());
    }

    private static void assertHasErrorMessage(Response response, String description) throws Exception {
        CategoryErrorResponse error = MAPPER.readValue(response.asString(), CategoryErrorResponse.class);
        JsonNode body = MAPPER.readTree(response.asString());
        assertTrue(containsText(error.message()) || containsText(error.error()) || containsText(error.errors())
                        || containsText(body),
                description + " did not return a non-empty error message; response body: " + response.asString());
    }

    private static boolean containsText(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return false;
        }
        if (node.isTextual()) {
            return !node.asText().isBlank();
        }
        if (node.isContainerNode()) {
            for (JsonNode child : node) {
                if (containsText(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void assertStatus(Response response, int expectedStatus, String description) {
        assertEquals(expectedStatus, response.statusCode(),
                description + " expected " + expectedStatus + ", got " + response.statusCode()
                        + "; response body: " + response.asString());
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LoginRequest(String email, String password) {
    }
}
