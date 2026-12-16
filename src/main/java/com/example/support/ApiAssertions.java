package com.example.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.response.Response;
import java.util.Collection;

public final class ApiAssertions {
    private static final ObjectMapper JSON = new ObjectMapper();
    private ApiAssertions() { }
    public static void status(Response r, int expected, String description) {
        if (r.statusCode() != expected) throw new AssertionError(description + " expected HTTP " + expected + " but got HTTP " + r.statusCode());
    }
    public static void statusIn(Response r, Collection<Integer> expected, String description) {
        if (!expected.contains(r.statusCode())) throw new AssertionError(description + " expected one of " + expected + " but got HTTP " + r.statusCode());
    }
    public static void error(Response r, int status, String message, String description) {
        status(r, status, description);
        try { JsonNode n = JSON.readTree(r.asString()); if (n == null || !message.equals(n.path("message").asText())) throw new AssertionError(description + " returned unexpected error message"); }
        catch (AssertionError e) { throw e; }
        catch (Exception e) { throw new AssertionError(description + " returned invalid JSON error"); }
    }
    public static String summary(Response r) { return "HTTP " + r.statusCode() + "; response body omitted"; }
}
