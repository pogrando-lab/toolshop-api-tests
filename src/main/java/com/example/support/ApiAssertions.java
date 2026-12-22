package com.example.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.response.Response;

import java.util.Collection;
import java.util.regex.Pattern;

public final class ApiAssertions {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_SUMMARY_LENGTH = 300;
    private static final Pattern SECRET_JSON_FIELD = Pattern.compile(
            "\"(access_token|refresh_token|token|password|secret)\"\\s*:\\s*\"[^\"]*\"",
            Pattern.CASE_INSENSITIVE
    );

    private ApiAssertions() {
    }

    public static void status(Response r, int expected, String description) {
        if (r.statusCode() != expected) {
            throw new AssertionError(description + " expected HTTP " + expected + " but got HTTP " + r.statusCode()
                    + "; " + summary(r));
        }
    }

    public static void statusIn(Response r, Collection<Integer> expected, String description) {
        if (!expected.contains(r.statusCode())) {
            throw new AssertionError(description + " expected one of " + expected + " but got HTTP " + r.statusCode()
                    + "; " + summary(r));
        }
    }

    public static void error(Response r, int status, String message, String description) {
        status(r, status, description);
        try {
            JsonNode n = JSON.readTree(r.asString());
            if (n == null || !message.equals(n.path("message").asText())) {
                throw new AssertionError(description + " returned unexpected error message; " + summary(r));
            }
        } catch (AssertionError e) {
            throw e;
        } catch (Exception e) {
            throw new AssertionError(description + " returned invalid JSON error; " + summary(r));
        }
    }

    public static String summary(Response r) {
        if (r == null) {
            return "no response";
        }
        String raw = r.asString();
        if (raw == null || raw.isBlank()) {
            return "HTTP " + r.statusCode() + "; empty body";
        }
        String masked = SECRET_JSON_FIELD.matcher(raw).replaceAll("\"$1\":\"***\"");
        String singleLine = masked.replaceAll("\\s+", " ").trim();
        if (singleLine.length() > MAX_SUMMARY_LENGTH) {
            singleLine = singleLine.substring(0, MAX_SUMMARY_LENGTH) + "...";
        }
        return "HTTP " + r.statusCode() + "; body=" + singleLine;
    }
}
