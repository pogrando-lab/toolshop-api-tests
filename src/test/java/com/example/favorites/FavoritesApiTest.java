package com.example.favorites;

import com.example.categories.CategoryResponse;
import com.example.support.ApiTestSupport;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FavoritesApiTest {
    private static final String DEFAULT_USER_EMAIL = "customer@practicesoftwaretesting.com";
    private static final String DEFAULT_USER_PASSWORD = "welcome01";
    private static final String DEFAULT_ADMIN_EMAIL = "admin@practicesoftwaretesting.com";
    private static final String DEFAULT_ADMIN_PASSWORD = "welcome01";
    private static final String FAVORITE_ROUTE = "/favorites/{favoriteId}";
    private static final String INVALID_TOKEN = "invalid-token";

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private static RequestSpecification baseRequest;
    private static String userToken;
    private static String adminToken;
    private static volatile List<String> cachedProductIds;

    private final Map<String, String> createdFavoriteTokens = new LinkedHashMap<>();

    @BeforeAll
    static void setUp() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "favorites");
        baseRequest = ApiTestSupport.baseRequest().accept(ContentType.JSON);

        String userEmail = ApiTestSupport.accountSetting("favorites", "user", "email", DEFAULT_USER_EMAIL);
        userToken = ApiTestSupport.login(baseRequest, userEmail,
                ApiTestSupport.accountPassword("favorites", "user", userEmail, DEFAULT_USER_PASSWORD), "user");
        adminToken = ApiTestSupport.login(baseRequest,
                ApiTestSupport.accountSetting("favorites", "admin", "email", DEFAULT_ADMIN_EMAIL),
                ApiTestSupport.accountSetting("favorites", "admin", "password", DEFAULT_ADMIN_PASSWORD), "admin");
    }

    @AfterEach
    void cleanUpFavorites() {
        List<Executable> cleanup = new ArrayList<>();
        for (Map.Entry<String, String> created : createdFavoriteTokens.entrySet()) {
            cleanup.add(() -> {
                List<String> tokens = cleanupTokens(created.getValue());
                boolean deleted = false;
                boolean allNotFound = true;
                Response lastResponse = null;
                for (String token : tokens) {
                    lastResponse = deleteFavorite(token, created.getKey());
                    if (lastResponse.statusCode() == 204) {
                        deleted = true;
                        break;
                    }
                    if (lastResponse.statusCode() != 404) {
                        allNotFound = false;
                    }
                }
                assertNotNull(lastResponse, "No response was received while cleaning favorite " + created.getKey());
                assertTrue(deleted || allNotFound,
                        "Cleanup DELETE " + FAVORITE_ROUTE + " expected 204 or 404, got "
                                + lastResponse.statusCode() + "; response body: " + lastResponse.asString());
            });
        }
        try {
            assertAll("Favorite cleanup", cleanup);
        } finally {
            createdFavoriteTokens.clear();
        }
    }

    @Test
    void userGetsFavoritesWithProductDetails() {
        FavoriteResponse created = createFavorite(userToken, availableProductId(userToken));
        Response response = getFavorites(userToken);
        assertStatus(response, 200, "GET /favorites as user");

        List<FavoriteWithProductResponse> favorites = response.as(
                new TypeRef<>() {
                });
        FavoriteWithProductResponse favorite = favorites.stream()
                .filter(item -> created.id().equals(item.id()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "GET /favorites did not include the created favorite; response body: " + response.asString()));

        assertFavoriteFields(favorite, created, responseBody(response));
    }

    @Test
    void adminCannotListUserFavorites() {
        Response response = getFavorites(adminToken);
        assertStatus(response, 403, "GET /favorites as admin");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void listingFavoritesWithoutValidTokenReturns401(String tokenMode) {
        Response response = getFavorites(tokenMode.equals("missing") ? null : INVALID_TOKEN);
        assertError(response, 401, "Unauthorized",
                "GET /favorites with " + tokenMode + " token");
    }

    @Test
    void favoritesUnknownRouteReturns404() {
        Response response = given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + userToken)
                .get("/favorites/not-a-favorite/extra")
                .then()
                .extract()
                .response();

        assertError(response, 404, "Resource not found",
                "GET /favorites/not-a-favorite/extra");
    }

    @Test
    void favoritesUnsupportedMethodReturns405() {
        Response response = given()
                .spec(baseRequest)
                .delete("/favorites")
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "DELETE /favorites");
    }

    @Test
    void userCanAddFavoriteAndReceivesIdentifiers() {
        String productId = availableProductId(userToken);
        Response response = postFavorite(jsonRequest(userToken), productId, userToken);
        assertStatus(response, 200, "POST /favorites as user");

        FavoriteResponse favorite = response.as(FavoriteResponse.class);
        assertAll("POST /favorites response",
                () -> assertEquals(productId, favorite.productId(), responseBody(response)),
                () -> assertNotNull(favorite.userId(), responseBody(response)),
                () -> assertNotNull(favorite.id(), responseBody(response)));
    }

    @Test
    void adminCannotAddFavorite() {
        Response response = postFavorite(jsonRequest(adminToken), availableProductId(adminToken), adminToken);
        assertStatus(response, 403, "POST /favorites as admin");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void addingFavoriteWithoutValidTokenReturns401(String tokenMode) {
        RequestSpecification request = tokenMode.equals("missing")
                ? jsonRequest(null)
                : jsonRequest(INVALID_TOKEN);
        Response response = postFavorite(request, availableProductId(userToken), userToken);

        assertError(response, 401, "Unauthorized",
                "POST /favorites with " + tokenMode + " token");
    }

    @Test
    void addingDuplicateFavoriteReturns409() throws Exception {
        FavoriteResponse existing = createFavorite(userToken, availableProductId(userToken));
        Response duplicate = postFavorite(jsonRequest(userToken), existing.productId(), userToken);

        assertStatus(duplicate, 409, "POST /favorites with a duplicate product_id");
        JsonNode body = MAPPER.readTree(duplicate.asString());
        assertTrue(body.has("message") || body.has("errors"),
                "Duplicate favorite response must include an error message; " + responseBody(duplicate));
    }

    @Test
    void addingFavoriteWithEmptyProductIdReturns422() {
        Response response = postFavorite(jsonRequest(userToken), (Object) "{\"product_id\":\"\"}", userToken);
        assertStatus(response, 422, "POST /favorites with an empty product_id");
    }

    @Test
    void addingFavoriteWithUnknownProductReturns422() {
        Response response = postFavorite(jsonRequest(userToken),
                new FavoriteRequest("missing-" + UUID.randomUUID()), userToken);
        assertStatus(response, 422, "POST /favorites with an unknown product_id");
    }

    @Test
    void addingFavoriteWithMalformedJsonReturns422() {
        Response response = postFavorite(jsonRequest(userToken), (Object) "{", userToken);
        assertStatus(response, 422, "POST /favorites with malformed JSON");
    }

    @Test
    void addingFavoriteWithUnsupportedContentTypeReturns415() {
        Response response = given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + userToken)
                .contentType("text/plain")
                .body("{\"product_id\":\"missing-" + UUID.randomUUID() + "\"}")
                .post("/favorites")
                .then()
                .extract()
                .response();

        assertStatus(response, 415, "POST /favorites with text/plain");
    }

    @Test
    void addFavoriteUnknownRouteReturns404() {
        Response response = jsonRequest(userToken)
                .body(new FavoriteRequest(availableProductId(userToken)))
                .post("/favorites/not-a-favorite/extra")
                .then()
                .extract()
                .response();

        assertError(response, 404, "Resource not found",
                "POST /favorites/not-a-favorite/extra");
    }

    @Test
    void addFavoriteUnsupportedMethodReturns405() {
        Response response = jsonRequest(userToken)
                .body(new FavoriteRequest(availableProductId(userToken)))
                .put("/favorites")
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "PUT /favorites");
    }

    @Test
    void userGetsFavoriteById() {
        FavoriteResponse created = createFavorite(userToken, availableProductId(userToken));
        Response response = getFavorite(userToken, created.id());
        assertStatus(response, 200, "GET /favorites/{favoriteId} as user");

        FavoriteResponse favorite = response.as(FavoriteResponse.class);
        assertAll("GET /favorites/{favoriteId} response",
                () -> assertEquals(created.id(), favorite.id(), responseBody(response)),
                () -> assertEquals(created.productId(), favorite.productId(), responseBody(response)),
                () -> assertEquals(created.userId(), favorite.userId(), responseBody(response)));
    }

    @Test
    void adminCannotGetUserFavoriteById() {
        FavoriteResponse favorite = createFavorite(userToken, availableProductId(userToken));
        Response response = getFavorite(adminToken, favorite.id());
        assertStatus(response, 403, "GET /favorites/{favoriteId} as admin");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void gettingFavoriteWithoutValidTokenReturns401(String tokenMode) {
        FavoriteResponse favorite = createFavorite(userToken, availableProductId(userToken));
        String token = tokenMode.equals("missing") ? null : INVALID_TOKEN;
        Response response = getFavorite(token, favorite.id());

        assertError(response, 401, "Unauthorized",
                "GET /favorites/{favoriteId} with " + tokenMode + " token");
    }

    @Test
    void getUnknownFavoriteReturns404() {
        Response response = getFavorite(userToken, unknownId());
        assertError(response, 404, "Requested item not found",
                "GET /favorites/{favoriteId} with an unknown id");
    }

    @Test
    void getFavoriteUnsupportedMethodReturns405() {
        FavoriteResponse favorite = createFavorite(userToken, availableProductId(userToken));
        Response response = given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + userToken)
                .pathParam("favoriteId", favorite.id())
                .put(FAVORITE_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "PUT " + FAVORITE_ROUTE);
    }

    @Test
    void userDeletesFavoriteAndItCanNoLongerBeRead() {
        FavoriteResponse favorite = createFavorite(userToken, availableProductId(userToken));
        Response response = deleteFavorite(userToken, favorite.id());
        assertStatus(response, 204, "DELETE /favorites/{favoriteId} as user");
        createdFavoriteTokens.remove(favorite.id());
        assertTrue(response.asString().isBlank(),
                "DELETE /favorites/{favoriteId} should return an empty body; " + responseBody(response));

        Response getResponse = getFavorite(userToken, favorite.id());
        assertError(getResponse, 404, "Requested item not found",
                "GET /favorites/{favoriteId} after deletion");
    }

    @Test
    void adminCannotDeleteUserFavorite() {
        FavoriteResponse favorite = createFavorite(userToken, availableProductId(userToken));
        Response response = deleteFavorite(adminToken, favorite.id());
        if (response.statusCode() == 204) {
            createdFavoriteTokens.remove(favorite.id());
        }
        assertStatus(response, 403, "DELETE /favorites/{favoriteId} as admin");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void deletingFavoriteWithoutValidTokenReturns401(String tokenMode) {
        FavoriteResponse favorite = createFavorite(userToken, availableProductId(userToken));
        String token = tokenMode.equals("missing") ? null : INVALID_TOKEN;
        Response response = deleteFavorite(token, favorite.id());

        assertError(response, 401, "Unauthorized",
                "DELETE /favorites/{favoriteId} with " + tokenMode + " token");
    }

    @Test
    void deleteUnknownFavoriteReturns404() {
        Response response = deleteFavorite(userToken, unknownId());
        assertError(response, 404, "Requested item not found",
                "DELETE /favorites/{favoriteId} with an unknown id");
    }

    @Test
    void deleteFavoriteWithMalformedIdReturns422() {
        Response response = deleteFavorite(userToken, "not-a-favorite-id");
        assertStatus(response, 422, "DELETE /favorites/{favoriteId} with a malformed id");
    }

    @Test
    void deleteFavoriteUnsupportedMethodReturns405() {
        FavoriteResponse favorite = createFavorite(userToken, availableProductId(userToken));
        Response response = given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + userToken)
                .pathParam("favoriteId", favorite.id())
                .put(FAVORITE_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "PUT " + FAVORITE_ROUTE + " for a delete request");
    }

    private static Response getFavorites(String token) {
        RequestSpecification request = token == null
                ? given().spec(baseRequest)
                : ApiTestSupport.bearerRequest(baseRequest, token);
        return request.get("/favorites").then().extract().response();
    }

    private static Response getFavorite(String token, String favoriteId) {
        RequestSpecification request = token == null
                ? given().spec(baseRequest)
                : ApiTestSupport.bearerRequest(baseRequest, token);
        request.pathParam("favoriteId", favoriteId);
        return request.get(FAVORITE_ROUTE).then().extract().response();
    }

    private static Response deleteFavorite(String token, String favoriteId) {
        RequestSpecification request = token == null
                ? given().spec(baseRequest)
                : ApiTestSupport.bearerRequest(baseRequest, token);
        request.pathParam("favoriteId", favoriteId);
        return request.delete(FAVORITE_ROUTE).then().extract().response();
    }

    private FavoriteResponse createFavorite(String token, String productId) {
        Response response = postFavorite(jsonRequest(token), productId, token);
        assertTrue(response.statusCode() == 200 || response.statusCode() == 201,
                "Could not create a favorite fixture for product " + productId + "; "
                        + responseBody(response));
        FavoriteResponse favorite = response.as(FavoriteResponse.class);
        assertNotNull(favorite.id(), "POST /favorites did not return id; " + responseBody(response));
        assertFalse(favorite.id().isBlank(), "POST /favorites returned a blank id; " + responseBody(response));
        return favorite;
    }

    private Response postFavorite(RequestSpecification request, String productId, String cleanupToken) {
        Response response = given()
                .spec(request)
                .body(new FavoriteRequest(productId))
                .post("/favorites")
                .then()
                .extract()
                .response();
        trackCreatedFavorite(response, cleanupToken);
        return response;
    }

    private Response postFavorite(RequestSpecification request, Object body, String cleanupToken) {
        Response response = given()
                .spec(request)
                .body(body)
                .post("/favorites")
                .then()
                .extract()
                .response();
        trackCreatedFavorite(response, cleanupToken);
        return response;
    }

    private void trackCreatedFavorite(Response response, String cleanupToken) {
        if (response.statusCode() == 200 || response.statusCode() == 201) {
            FavoriteResponse created = response.as(FavoriteResponse.class);
            if (created.id() != null && !created.id().isBlank()) {
                createdFavoriteTokens.putIfAbsent(created.id(), cleanupToken);
            }
        }
    }

    private static String availableProductId(String token) {
        Response favoritesResponse = getFavorites(token);
        assertStatus(favoritesResponse, 200, "GET /favorites while selecting an available product");
        List<FavoriteWithProductResponse> favorites = favoritesResponse.as(
                new TypeRef<>() {
                });
        Set<String> favoriteProductIds = favorites.stream()
                .map(FavoriteWithProductResponse::productId)
                .collect(java.util.stream.Collectors.toSet());

        for (String productId : allProductIds()) {
            if (!favoriteProductIds.contains(productId)) {
                return productId;
            }
        }
        throw new AssertionError("No product without an existing favorite was found");
    }

    private static List<String> allProductIds() {
        if (cachedProductIds != null) {
            return cachedProductIds;
        }
        synchronized (FavoritesApiTest.class) {
            if (cachedProductIds != null) {
                return cachedProductIds;
            }
            Response firstPage = getProductsPage(1);
            int lastPage = firstPage.jsonPath().getInt("last_page");
            assertTrue(lastPage >= 1,
                    "GET /products?page=1 returned invalid last_page=" + lastPage + "; "
                            + responseBody(firstPage));
            Set<String> productIds = new LinkedHashSet<>();
            for (int page = 1; page <= lastPage; page++) {
                Response products = page == 1 ? firstPage : getProductsPage(page);
                List<String> pageIds = products.jsonPath().getList("data.id", String.class);
                assertNotNull(pageIds, "GET /products?page=" + page
                        + " omitted data.id; " + responseBody(products));
                assertFalse(pageIds.stream().anyMatch(id -> id == null || id.isBlank()),
                        "GET /products?page=" + page + " returned a blank product id; "
                                + responseBody(products));
                productIds.addAll(pageIds);
            }
            assertFalse(productIds.isEmpty(), "GET /products returned no product IDs");
            cachedProductIds = List.copyOf(productIds);
            return cachedProductIds;
        }
    }

    private static Response getProductsPage(int page) {
        Response response = given()
                .spec(baseRequest)
                .queryParam("page", page)
                .get("/products")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /products?page=" + page);
        return response;
    }

    private static RequestSpecification jsonRequest(String token) {
        return ApiTestSupport.jsonRequest(baseRequest, token);
    }

    private static List<String> cleanupTokens(String preferredToken) {
        List<String> tokens = new ArrayList<>();
        if (preferredToken != null) {
            tokens.add(preferredToken);
        }
        if (!tokens.contains(userToken)) {
            tokens.add(userToken);
        }
        if (!tokens.contains(adminToken)) {
            tokens.add(adminToken);
        }
        return tokens;
    }

    private static void assertFavoriteFields(
            FavoriteWithProductResponse favorite,
            FavoriteResponse expected,
            String body
    ) {
        assertAll("GET /favorites element",
                () -> assertEquals(expected.id(), favorite.id(), body),
                () -> assertEquals(expected.productId(), favorite.productId(), body),
                () -> assertEquals(expected.userId(), favorite.userId(), body),
                () -> assertNotNull(favorite.product(), body));

        FavoriteProductResponse product = favorite.product();
        assertNotNull(product, body);
        assertAll("GET /favorites product",
                () -> assertNotNull(product.id(), body),
                () -> assertNotNull(product.name(), body),
                () -> assertNotNull(product.description(), body),
                () -> assertNotNull(product.price(), body),
                () -> assertNotNull(product.locationOffer(), body),
                () -> assertNotNull(product.rental(), body),
                () -> assertNotNull(product.inStock(), body),
                () -> assertNotNull(product.co2Rating(), body),
                () -> assertNotNull(product.ecoFriendly(), body),
                () -> assertNotNull(product.brand(), body),
                () -> assertNotNull(product.category(), body),
                () -> assertNotNull(product.productImage(), body));

        assertNotNull(product.brand(), body);
        assertAll("GET /favorites brand",
                () -> assertNotNull(product.brand().id(), body),
                () -> assertNotNull(product.brand().name(), body),
                () -> assertNotNull(product.brand().slug(), body));
        assertNotNull(product.category(), body);
        CategoryResponse category = product.category();
        assertAll("GET /favorites category",
                () -> assertNotNull(category.id(), body),
                () -> assertNotNull(category.name(), body),
                () -> assertNotNull(category.slug(), body));
        assertNotNull(product.productImage(), body);
        FavoriteProductImageResponse image = product.productImage();
        assertAll("GET /favorites product_image",
                () -> assertNotNull(image.id(), body),
                () -> assertNotNull(image.byName(), body),
                () -> assertNotNull(image.byUrl(), body),
                () -> assertNotNull(image.sourceName(), body),
                () -> assertNotNull(image.sourceUrl(), body),
                () -> assertNotNull(image.fileName(), body),
                () -> assertNotNull(image.title(), body));
    }

    private static void assertError(Response response, int status, String message, String description) {
        ApiTestSupport.assertError(response, status, message, description);
    }

    private static void assertStatus(Response response, int expectedStatus, String description) {
        ApiTestSupport.assertStatus(response, expectedStatus, description);
    }

    private static String responseBody(Response response) {
        return ApiTestSupport.responseBody(response);
    }

    private static String unknownId() {
        return ApiTestSupport.unknownId();
    }

}
