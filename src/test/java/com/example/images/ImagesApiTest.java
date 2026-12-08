package com.example.images;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.support.ApiTestSupport;
import io.restassured.RestAssured;
import io.restassured.common.mapper.TypeRef;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImagesApiTest {
    private static final String IMAGES_ROUTE = "/images";
    private static final String UNKNOWN_IMAGES_ROUTE = "/images/not-found";

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private static RequestSpecification baseRequest;

    @BeforeAll
    static void setUp() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "images");
        baseRequest = ApiTestSupport.baseRequest("images");
    }

    @Test
    void getImagesReturnsArrayWithAllRequiredFields() {
        Response response = getImages();
        assertStatus(response, 200, "GET " + IMAGES_ROUTE + " with Accept: application/json");
        assertValidImageArray(response);
    }

    @Test
    void getImagesWithoutExplicitAcceptHeaderReturnsJson() {
        Response response = given()
                .spec(baseRequest)
                .get(IMAGES_ROUTE)
                .then()
                .extract()
                .response();

        assertStatus(response, 200, "GET " + IMAGES_ROUTE + " without an Accept header");
        assertJsonContentType(response, "GET " + IMAGES_ROUTE + " without an Accept header");
        assertValidImageArray(response);
    }

    @Test
    void getImagesWithWildcardAcceptReturnsJson() {
        Response response = given()
                .spec(baseRequest)
                .accept("*/*")
                .get(IMAGES_ROUTE)
                .then()
                .extract()
                .response();

        assertStatus(response, 200, "GET " + IMAGES_ROUTE + " with Accept: */*");
        assertJsonContentType(response, "GET " + IMAGES_ROUTE + " with Accept: */*");
        assertValidImageArray(response);
    }

    @Test
    void getImagesWithUnknownQueryParameterStillReturnsArray() {
        Response response = given()
                .spec(baseRequest)
                .accept(ContentType.JSON)
                .queryParam("unused", "value")
                .get(IMAGES_ROUTE)
                .then()
                .extract()
                .response();

        assertStatus(response, 200, "GET " + IMAGES_ROUTE + " with an unused query parameter");
        assertValidImageArray(response);
    }

    @Test
    void unknownImagesRouteReturns404() {
        Response response = given()
                .spec(baseRequest)
                .accept(ContentType.JSON)
                .get(UNKNOWN_IMAGES_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 404, "Requested item not found", "GET " + UNKNOWN_IMAGES_ROUTE);
    }

    @Test
    void postImagesReturns405() {
        Response response = given()
                .spec(baseRequest)
                .accept(ContentType.JSON)
                .post(IMAGES_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "POST " + IMAGES_ROUTE);
    }

    @Test
    void putImagesReturns405() {
        Response response = given()
                .spec(baseRequest)
                .accept(ContentType.JSON)
                .put(IMAGES_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "PUT " + IMAGES_ROUTE);
    }

    @Test
    void deleteImagesReturns405() {
        Response response = given()
                .spec(baseRequest)
                .accept(ContentType.JSON)
                .delete(IMAGES_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "DELETE " + IMAGES_ROUTE);
    }

    @Test
    void queryImagesReturns405() {
        Response response = given()
                .spec(baseRequest)
                .contentType(ContentType.JSON)
                .body("{\"q\":\"drill\"}")
                .request("QUERY", IMAGES_ROUTE)
                .then()
                .extract()
                .response();

        assertError(response, 405, "Method is not allowed for the requested route",
                "QUERY " + IMAGES_ROUTE);
    }

    private static Response getImages() {
        return given()
                .spec(baseRequest)
                .accept(ContentType.JSON)
                .get(IMAGES_ROUTE)
                .then()
                .extract()
                .response();
    }

    private static void assertValidImageArray(Response response) {
        assertJsonContentType(response, "GET " + IMAGES_ROUTE);
        List<ImageResponse> images = response.as(new TypeRef<>() {
        });
        assertNotNull(images, "GET " + IMAGES_ROUTE + " returned no array; " + responseBody(response));
        assertFalse(images.isEmpty(), "GET " + IMAGES_ROUTE + " returned an empty array; " + responseBody(response));
        for (ImageResponse image : images) {
            assertNotNull(image, "GET " + IMAGES_ROUTE + " returned a null image; " + responseBody(response));
            if (image == null) {
                continue;
            }
            assertAll("Image " + image.id(),
                    () -> assertNotBlank(image.id(), "id", response),
                    () -> assertNotBlank(image.byName(), "by_name", response),
                    () -> assertNotBlank(image.byUrl(), "by_url", response),
                    () -> assertNotBlank(image.sourceName(), "source_name", response),
                    () -> assertNotBlank(image.sourceUrl(), "source_url", response),
                    () -> assertNotBlank(image.fileName(), "file_name", response),
                    () -> assertNotBlank(image.title(), "title", response));
        }
    }

    private static void assertNotBlank(String value, String field, Response response) {
        assertNotNull(value, "Image field " + field + " was null; " + responseBody(response));
        assertFalse(value.isBlank(), "Image field " + field + " was blank; " + responseBody(response));
    }

    private static void assertJsonContentType(Response response, String description) {
        String contentType = response.getContentType();
        assertNotNull(contentType, description + " did not return Content-Type; " + responseBody(response));
        assertTrue(contentType.toLowerCase().contains("application/json"),
                description + " expected application/json but got " + contentType + "; "
                        + responseBody(response));
    }

    private static void assertError(Response response, int status, String message, String description) {
        ApiTestSupport.assertError(response, status, message, description);
    }

    private static void assertStatus(Response response, int status, String description) {
        ApiTestSupport.assertStatus(response, status, description);
    }

    private static String responseBody(Response response) {
        return ApiTestSupport.responseBody(response);
    }

}
