package com.example.report;

import com.example.support.ApiTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Set;

import static com.example.support.TestChecks.*;

public class ReportApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final List<ReportCase> REPORTS = List.of(
            new ReportCase("/reports/total-sales-per-country", new String[]{"billing_country", "total_sales"}, 0, false),
            new ReportCase("/reports/top10-purchased-products", new String[]{"name", "count"}, 10, false),
            new ReportCase("/reports/top10-best-selling-categories", new String[]{"category_name", "total_earned"}, 10, false),
            new ReportCase("/reports/total-sales-of-years", new String[]{"year", "total"}, 0, false),
            new ReportCase("/reports/average-sales-per-month", new String[]{"month", "average", "amount"}, 0, false),
            new ReportCase("/reports/average-sales-per-week", new String[]{"week", "average", "amount"}, 0, false),
            new ReportCase("/reports/customers-by-country", new String[]{"amount", "country"}, 0, false)
    );
    private static RequestSpecification base;
    private static String adminToken;
    private static String userToken;

    @BeforeClass
    static void configure() {
        RestAssured.config = ApiTestSupport.restAssuredConfig(MAPPER, "report");
        base = ApiTestSupport.baseRequest("report");
        adminToken = ApiTestSupport.login(base,
                ApiTestSupport.accountSetting("report", "admin", "email", ApiTestSupport.defaultAccountEmail("admin")),
                ApiTestSupport.accountSetting("report", "admin", "password", ""), "admin");
        String userEmail = ApiTestSupport.accountSetting("report", "user", "email", ApiTestSupport.defaultAccountEmail("user"));
        userToken = ApiTestSupport.login(base, userEmail,
                ApiTestSupport.accountPassword("report", "user", userEmail, ""), "user");
    }

    @Test
    void totalSalesPerCountry() throws Exception { verify(REPORTS.get(0)); }

    @Test
    void topPurchasedProducts() throws Exception { verify(REPORTS.get(1)); }

    @Test
    void bestSellingCategories() throws Exception { verify(REPORTS.get(2)); }

    @Test
    void totalSalesOfYearsDefaultsAndExample() throws Exception {
        verify(REPORTS.get(3));
        verifyExample(REPORTS.get(3), "years", "2");
        assertAll("years boundary values",
                () -> checkBoundary(REPORTS.get(3), "years", "0"),
                () -> checkBoundary(REPORTS.get(3), "years", "-1"),
                () -> checkBoundary(REPORTS.get(3), "years", "abc"));
    }

    @Test
    void averageSalesPerMonthDefaultsAndExample() throws Exception {
        verify(REPORTS.get(4));
        verifyExample(REPORTS.get(4), "year", "2021");
        assertAll("monthly year boundary values",
                () -> checkBoundary(REPORTS.get(4), "year", "0"),
                () -> checkBoundary(REPORTS.get(4), "year", "1900"),
                () -> checkBoundary(REPORTS.get(4), "year", "abc"));
    }

    @Test
    void averageSalesPerWeekDefaultsAndExample() throws Exception {
        verify(REPORTS.get(5));
        verifyExample(REPORTS.get(5), "year", "2021");
        assertAll("weekly year boundary values",
                () -> checkBoundary(REPORTS.get(5), "year", "0"),
                () -> checkBoundary(REPORTS.get(5), "year", "1900"),
                () -> checkBoundary(REPORTS.get(5), "year", "abc"));
    }

    @Test
    void customersByCountry() throws Exception { verify(REPORTS.get(6)); }

    private static void verify(ReportCase report) throws Exception {
        Response anonymous = ApiTestSupport.request(base).get(report.path());
        assertStatus(anonymous, 401, "GET " + report.path() + " without token");
        Response admin = getReport(report.path(), null, null);
        assertArrayReport(admin, report);
        Response user = ApiTestSupport.bearerRequest(base, userToken).get(report.path());
        assertStatus(user, 403, "GET " + report.path() + " as ordinary user");
    }

    private static void verifyExample(ReportCase report, String parameter, String value) throws Exception {
        Response response = getReport(report.path(), parameter, value);
        assertArrayReport(response, new ReportCase(report.path() + "?" + parameter + "=" + value, report.fields(), report.limit(), false));
    }

    private static void checkBoundary(ReportCase report, String parameter, String value) throws Exception {
        String description = report.path() + "?" + parameter + "=" + value;
        Response response = getReport(report.path(), parameter, value);
        if (response.statusCode() == 200) {
            assertArrayReport(response, new ReportCase(description, report.fields(), report.limit(), false));
        } else {
            ApiTestSupport.assertStatusOneOf(response, Set.of(400, 422), description);
            JsonNode error = MAPPER.readTree(response.asString());
            assertTrue(error.isObject() && (error.has("message") || error.has("errors")),
                    "Expected JSON error message/errors; " + ApiTestSupport.responseBody(response));
        }
    }

    private static Response getReport(String path, String parameter, String value) throws InterruptedException {
        var request = ApiTestSupport.bearerRequest(base, adminToken);
        if (parameter != null) request.queryParam(parameter, value);
        Response response = request.get(path);
        if (path.equals("/reports/total-sales-of-years") && response.statusCode() == 500) {
            Thread.sleep(750);
            var retry = ApiTestSupport.bearerRequest(base, adminToken);
            if (parameter != null) retry.queryParam(parameter, value);
            response = retry.get(path);
        }
        return response;
    }

    private static void assertArrayReport(Response response, ReportCase report) throws Exception {
        assertStatus(response, 200, "GET " + report.path() + " as admin");
        JsonNode body = MAPPER.readTree(response.asString());
        assertTrue(body.isArray(), "Expected JSON array; " + ApiTestSupport.responseBody(response));
        if (report.requireNonEmpty())
            assertFalse(body.isEmpty(), "Expected non-empty report data; " + ApiTestSupport.responseBody(response));
        if (report.limit() > 0)
            assertTrue(body.size() <= report.limit(), "Expected at most " + report.limit() + " rows; " + ApiTestSupport.responseBody(response));
        for (JsonNode row : body) {
            for (String field : report.fields())
                assertTrue(row.has(field), "Missing " + field + " in " + report.path() + "; " + ApiTestSupport.responseBody(response));
            for (String field : report.fields()) {
                JsonNode value = row.path(field);
                if (isNumericField(field))
                    assertTrue(isNumeric(value), "Expected numeric value in " + field + "; " + ApiTestSupport.responseBody(response));
                else
                    assertTrue(value.isTextual(), "Expected string value in " + field + "; " + ApiTestSupport.responseBody(response));
            }
        }
    }

    private static boolean isNumericField(String field) {
        return List.of("total_sales", "total_earned", "count", "year", "total", "month", "week", "average", "amount").contains(field);
    }

    private static boolean isNumeric(JsonNode value) {
        if (value.isNumber()) return true;
        if (!value.isTextual()) return false;
        try {
            Double.parseDouble(value.asText());
            return true;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static void assertStatus(Response response, int expected, String description) {
        ApiTestSupport.assertStatus(response, expected, description);
    }

    private record ReportCase(String path, String[] fields, int limit, boolean requireNonEmpty) { }
}
