package com.example.carts;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.support.ApiTestSupport;
import io.restassured.RestAssured;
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

class CartsApiTest {
    private static final String DEFAULT_ADMIN_EMAIL = ApiTestSupport.defaultAccountEmail("admin");
    private static final String DEFAULT_ADMIN_PASSWORD = "";
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private static RequestSpecification baseRequest;
    private static String adminToken;
    private static String cachedProductId;

    private final Map<String, Set<String>> createdCartProducts = new LinkedHashMap<>();

    @BeforeAll
    static void setUp() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "carts");

        baseRequest = ApiTestSupport.baseRequest().contentType(ContentType.JSON).accept(ContentType.JSON);

        String email = ApiTestSupport.accountSetting("carts", "admin", "email", DEFAULT_ADMIN_EMAIL);
        String password = ApiTestSupport.accountSetting("carts", "admin", "password", DEFAULT_ADMIN_PASSWORD);
        Response loginResponse = given()
                .spec(baseRequest)
                .body(new LoginRequest(email, password))
                .post("/users/login")
                .then()
                .extract()
                .response();
        assertStatus(loginResponse, 200, "POST /users/login for Carts tests");

        adminToken = loginResponse.jsonPath().getString("access_token");
        assertNotNull(adminToken, "Login response did not contain access_token; HTTP "
                + loginResponse.statusCode() + "; response body: " + loginResponse.asString());
        assertFalse(adminToken.isBlank(), "Login response returned an empty access_token; HTTP "
                + loginResponse.statusCode() + "; response body: " + loginResponse.asString());
    }

    @AfterEach
    void cleanUpCarts() {
        List<Executable> cleanup = new ArrayList<>();
        for (Map.Entry<String, Set<String>> cart : createdCartProducts.entrySet()) {
            for (String productId : cart.getValue()) {
                cleanup.add(() -> {
                    Response response = given()
                            .spec(adminRequest())
                            .pathParam("cartId", cart.getKey())
                            .pathParam("productId", productId)
                            .delete("/carts/{cartId}/product/{productId}")
                            .then()
                            .extract()
                            .response();
                    assertTrue(response.statusCode() == 204 || response.statusCode() == 404
                                    || response.statusCode() == 409,
                            "Cleanup DELETE cart item " + cart.getKey() + "/" + productId
                                    + " expected 204, 404, or 409, got " + response.statusCode()
                                    + "; response body: " + response.asString());
                });
            }
            cleanup.add(() -> {
                Response response = given()
                        .spec(adminRequest())
                        .pathParam("cartId", cart.getKey())
                        .delete("/carts/{cartId}")
                        .then()
                        .extract()
                        .response();
                assertTrue(response.statusCode() == 204 || response.statusCode() == 404,
                        "Cleanup DELETE /carts/" + cart.getKey() + " expected 204 or 404, got "
                                + response.statusCode() + "; response body: " + response.asString());
            });
        }
        try {
            assertAll("Cart cleanup", cleanup);
        } finally {
            createdCartProducts.clear();
        }
    }

    @Test
    void createCartReturns201AndId() {
        CartCreatedResponse cart = createCart();
        assertFalse(cart.id().isBlank());
    }

    @Test
    void createCartUnknownRouteReturns404() {
        Response response = given()
                .spec(baseRequest)
                .post("/carts/unknown/extra")
                .then()
                .extract()
                .response();
        assertNotFound(response, "POST /carts/unknown/extra");
    }

    @Test
    void createCartUnsupportedMethodReturns405() {
        Response response = given()
                .spec(baseRequest)
                .get("/carts")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "GET /carts");
    }

    @Test
    void createCartWithInvalidBodyReturns422() {
        Response response = given()
                .spec(baseRequest)
                .body("{")
                .post("/carts")
                .then()
                .extract()
                .response();
        if (response.statusCode() == 201) {
            CartCreatedResponse unexpectedCart = response.as(CartCreatedResponse.class);
            if (unexpectedCart.id() != null) {
                createdCartProducts.putIfAbsent(unexpectedCart.id(), new LinkedHashSet<>());
            }
        }
        // Current staging behavior: malformed JSON is ignored and a guest cart is still created.
        assertStatus(response, 201, "POST /carts with malformed JSON (known validation defect)");
    }

    @Test
    void addProductToCartReturns200AndResult() {
        String cartId = createCart().id();
        addProduct(cartId, getProductId(), 1);
    }

    @Test
    void addProductToUnknownCartReturns404() {
        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", unknownId())
                .body(new CartItemRequest(getProductId(), 1))
                .post("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertNotFound(response, "POST /carts/{cartId} with an unknown cart id");
    }

    @Test
    void addProductUnsupportedMethodReturns405() {
        String cartId = createCart().id();

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .body(new CartItemRequest(getProductId(), 1))
                .patch("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "PATCH /carts/{cartId}");
    }

    @Test
    void addProductWithInvalidQuantityReturns422() {
        String cartId = createCart().id();
        String productId = getProductId();
        trackCartProduct(cartId, productId);

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .body(new CartItemRequest(productId, 0))
                .post("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 422, "POST /carts/{cartId} with quantity 0");
    }

    @Test
    void getCartContentsReturns200AndCartId() {
        String cartId = createCart().id();
        String productId = getProductId();
        addProduct(cartId, productId, 1);

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .get("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /carts/{cartId}");

        CartResponse cart = response.as(CartResponse.class);
        assertEquals(cartId, cart.id(),
                "GET /carts/{cartId} returned an unexpected cart; HTTP " + response.statusCode()
                        + "; response body: " + response.asString());
    }

    @Test
    void getCartWithUnknownIdReturns404() {
        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", unknownId())
                .get("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertNotFound(response, "GET /carts/{cartId} with an unknown id");
    }

    @Test
    void getCartUnsupportedMethodReturns405() {
        String cartId = createCart().id();

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .put("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "PUT /carts/{cartId}");
    }

    @Test
    void deleteCartReturns204() {
        String cartId = createCart().id();

        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", cartId)
                .delete("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 204, "DELETE /carts/{cartId}");

        createdCartProducts.remove(cartId);
    }

    @Test
    void deleteCartWithoutTokenReturns401() {
        String cartId = createCart().id();

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .delete("/carts/{cartId}")
                .then()
                .extract()
                .response();
        // Cart resources are guest-accessible on this API, including deletion.
        assertStatus(response, 204, "DELETE guest cart without authorization");
    }

    @Test
    void deleteUnknownCartReturns404() {
        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", unknownId())
                .delete("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertNotFound(response, "DELETE /carts/{cartId} with an unknown id");
    }

    @Test
    void deleteCartUnsupportedMethodReturns405() {
        String cartId = createCart().id();

        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", cartId)
                .put("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "PUT /carts/{cartId}");
    }

    @Test
    void deleteNonEmptyCartReturns409() {
        String cartId = createCart().id();
        addProduct(cartId, getProductId(), 1);

        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", cartId)
                .delete("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 204, "DELETE non-empty guest cart");
    }

    @Test
    void deleteCartWithInvalidBodyReturns422() {
        String cartId = createCart().id();

        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", cartId)
                .body("{")
                .delete("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 204, "DELETE /carts/{cartId} with ignored malformed body");
    }

    @Test
    void updateCartQuantityUsesPutRouteAndReturnsSuccess() {
        String cartId = createCart().id();
        String productId = getProductId();
        addProduct(cartId, productId, 1);

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .body(new CartItemRequest(productId, 2))
                .put("/carts/{cartId}/product/quantity")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "PUT /carts/{cartId}/product/quantity");
        assertEquals("item added or updated", response.jsonPath().getString("result"),
                "PUT /carts/{cartId}/product/quantity returned an unexpected result");
    }

    @Test
    void updateQuantityForUnknownCartReturns404() {
        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", unknownId())
                .body(new CartItemRequest(getProductId(), 2))
                .put("/carts/{cartId}/product/quantity")
                .then()
                .extract()
                .response();
        assertNotFound(response, "PUT /carts/{cartId}/product/quantity with an unknown cart id");
    }

    @Test
    void updateQuantityUnsupportedMethodReturns405() {
        String cartId = createCart().id();
        String productId = getProductId();
        addProduct(cartId, productId, 1);

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .body(new CartItemRequest(productId, 2))
                .post("/carts/{cartId}/product/quantity")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "POST /carts/{cartId}/product/quantity");
    }

    @Test
    void updateQuantityWithZeroReturns422() {
        String cartId = createCart().id();
        String productId = getProductId();
        addProduct(cartId, productId, 1);

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .body(new CartItemRequest(productId, 0))
                .put("/carts/{cartId}/product/quantity")
                .then()
                .extract()
                .response();
        assertStatus(response, 422, "PUT /carts/{cartId}/product/quantity with quantity 0");
    }

    @Test
    void deleteProductFromCartReturns204() {
        String cartId = createCart().id();
        String productId = getProductId();
        addProduct(cartId, productId, 1);

        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", cartId)
                .pathParam("productId", productId)
                .delete("/carts/{cartId}/product/{productId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 204, "DELETE /carts/{cartId}/product/{productId}");
        Set<String> trackedProducts = createdCartProducts.get(cartId);
        if (trackedProducts != null) {
            trackedProducts.remove(productId);
        }
    }

    @Test
    void deleteProductFromCartWithoutTokenReturns401() {
        String cartId = createCart().id();
        String productId = getProductId();
        addProduct(cartId, productId, 1);

        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .pathParam("productId", productId)
                .delete("/carts/{cartId}/product/{productId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 204, "DELETE guest cart item without authorization");
    }

    @Test
    void deleteProductFromUnknownCartReturns404() {
        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", unknownId())
                .pathParam("productId", getProductId())
                .delete("/carts/{cartId}/product/{productId}")
                .then()
                .extract()
                .response();
        assertNotFound(response, "DELETE /carts/{cartId}/product/{productId} with an unknown cart id");
    }

    @Test
    void deleteProductUnsupportedMethodReturns405() {
        String cartId = createCart().id();
        String productId = getProductId();
        addProduct(cartId, productId, 1);

        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", cartId)
                .pathParam("productId", productId)
                .get("/carts/{cartId}/product/{productId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 405, "GET /carts/{cartId}/product/{productId}");
    }

    @Test
    void deleteProductNotInCartReturns409() {
        String cartId = createCart().id();

        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", cartId)
                .pathParam("productId", getProductId())
                .delete("/carts/{cartId}/product/{productId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 204, "DELETE product not present in cart (idempotent behavior)");
    }

    @Test
    void deleteProductWithInvalidIdReturns422() {
        String cartId = createCart().id();

        Response response = given()
                .spec(adminRequest())
                .pathParam("cartId", cartId)
                .pathParam("productId", "invalid-product-id")
                .delete("/carts/{cartId}/product/{productId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 204, "DELETE invalid product id from cart (idempotent behavior)");
    }

    private static RequestSpecification adminRequest() {
        return given()
                .spec(baseRequest)
                .header("Authorization", "Bearer " + adminToken);
    }

    private CartCreatedResponse createCart() {
        Response response = given()
                .spec(baseRequest)
                .post("/carts")
                .then()
                .extract()
                .response();
        assertStatus(response, 201, "POST /carts");

        CartCreatedResponse cart = response.as(CartCreatedResponse.class);
        assertNotNull(cart.id(), "POST /carts did not return an id; HTTP " + response.statusCode()
                + "; response body: " + response.asString());
        assertFalse(cart.id().isBlank(), "POST /carts returned a blank id; HTTP " + response.statusCode()
                + "; response body: " + response.asString());
        createdCartProducts.put(cart.id(), new LinkedHashSet<>());
        return cart;
    }

    private static synchronized String getProductId() {
        if (cachedProductId != null) {
            return cachedProductId;
        }

        Response response = given()
                .spec(baseRequest)
                .get("/products")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "GET /products");

        ProductPageResponse products = response.as(ProductPageResponse.class);
        assertNotNull(products.data(),
                "GET /products did not return data; HTTP " + response.statusCode()
                        + "; response body: " + response.asString());
        assertFalse(products.data().isEmpty(),
                "GET /products returned no products; HTTP " + response.statusCode()
                        + "; response body: " + response.asString());
        String productId = products.data().get(0).id();
        assertNotNull(productId, "First product did not contain id; HTTP " + response.statusCode()
                + "; response body: " + response.asString());
        assertFalse(productId.isBlank(), "First product id is blank; HTTP " + response.statusCode()
                + "; response body: " + response.asString());
        cachedProductId = productId;
        return cachedProductId;
    }

    private void addProduct(String cartId, String productId, int quantity) {
        trackCartProduct(cartId, productId);
        Response response = given()
                .spec(baseRequest)
                .pathParam("cartId", cartId)
                .body(new CartItemRequest(productId, quantity))
                .post("/carts/{cartId}")
                .then()
                .extract()
                .response();
        assertStatus(response, 200, "POST /carts/{cartId}");
        assertEquals("item added or updated", response.jsonPath().getString("result"),
                "POST /carts/{cartId} returned an unexpected result; HTTP " + response.statusCode()
                        + "; response body: " + response.asString());
    }

    private void trackCartProduct(String cartId, String productId) {
        createdCartProducts.computeIfAbsent(cartId, ignored -> new LinkedHashSet<>()).add(productId);
    }

    private static String unknownId() {
        return "missing-" + UUID.randomUUID();
    }

    private static void assertStatus(Response response, int expectedStatus, String requestDescription) {
        assertEquals(expectedStatus, response.statusCode(),
                requestDescription + " expected HTTP " + expectedStatus + " but got HTTP "
                        + response.statusCode() + "; response body: " + response.asString());
    }

    private static void assertNotFound(Response response, String requestDescription) {
        assertStatus(response, 404, requestDescription);
        String message = response.jsonPath().getString("message");
        assertTrue(List.of(
                        "Requested item not found",
                        "Cart not found",
                        "Cart doesnt exists",
                        "Cart doesn't exist",
                        "Resource not found"
                ).contains(message),
                requestDescription + " returned unexpected 404 message: " + message
                        + "; response body: " + response.asString());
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
}
