package com.example.stream;

import com.example.support.ApiTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class StreamApiTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String PATH = "/sales-stream";
    private static URI baseUri;
    private static HttpClient client;

    @BeforeAll
    static void configure() {
        baseUri = URI.create(ApiTestSupport.baseUri("stream"));
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Test
    void emitsFiniteWellFormedSalesStream() throws Exception {
        HttpResponse<String> response = request("limit=3&interval=100&seed=42", null);
        assertStatus(response, 200, "basic sales stream");
        assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("text/event-stream"),
                "Unexpected Content-Type; " + diagnostic(response));
        List<Frame> frames = parse(response.body());
        assertStream(frames, 3, false);
    }

    @Test
    void seedProducesRepeatableSales() throws Exception {
        List<Frame> first = parse(request("limit=3&interval=100&seed=12345", null).body());
        List<Frame> second = parse(request("limit=3&interval=100&seed=12345", null).body());
        List<String> firstSales = salesSignature(first);
        List<String> secondSales = salesSignature(second);
        assertFalse(firstSales.isEmpty(), "Seeded stream emitted no sales");
        assertEquals(firstSales, secondSales, "Same seed produced different product/quantity sequence");
    }

    @Test
    void resumesSaleIdsAfterLastEventId() throws Exception {
        HttpResponse<String> response = request("limit=2&interval=100&seed=42", "10");
        assertStatus(response, 200, "resumed sales stream");
        List<Frame> frames = parse(response.body());
        assertStream(frames, 2, true);
        for (Frame frame : frames) {
            if ("sale".equals(frame.event())) assertTrue(Long.parseLong(frame.id()) > 10, "Sale id did not resume after 10; " + diagnostic(response));
        }
    }

    @Test
    void acceptsMinimumLimitAndInterval() throws Exception {
        HttpResponse<String> response = request("limit=1&interval=100&seed=1", null);
        assertStatus(response, 200, "minimum limit and interval");
        assertStream(parse(response.body()), 1, false);
    }

    @Test
    void handlesInvalidRangesAndTypes() throws Exception {
        for (String query : new String[]{"limit=0&interval=100", "limit=51&interval=100", "limit=1&interval=50", "limit=abc&interval=100"}) {
            HttpResponse<String> response = request(query, null);
            ApiTestSupport.assertStatusOneOf(response.statusCode(), Set.of(200, 400, 422), response.body(), "GET " + PATH + "?" + query);
            if (response.statusCode() == 200) {
                assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("text/event-stream"),
                        "200 response was not SSE; " + diagnostic(response));
                List<Frame> frames = parse(response.body());
                int effectiveLimit = query.startsWith("limit=51") ? 50 : query.startsWith("limit=1") ? 1 : 5;
                assertStream(frames, effectiveLimit, false);
            } else {
                assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("json"),
                        "Expected JSON validation error; " + diagnostic(response));
                JsonNode error = MAPPER.readTree(response.body());
                assertTrue(error.isObject() && (error.has("message") || error.has("errors")),
                        "Expected message/errors in validation response; " + diagnostic(response));
            }
        }
    }

    private static HttpResponse<String> request(String query, String lastEventId) throws Exception {
        URI uri = URI.create(baseUri.toString().replaceAll("/$", "") + PATH + "?" + query);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(60))
                .header("Accept", "text/event-stream")
                .GET();
        if (lastEventId != null) builder.header("Last-Event-ID", lastEventId);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertStream(List<Frame> frames, int limit, boolean resumed) throws Exception {
        assertFalse(frames.isEmpty(), "SSE response had no frames");
        assertEquals("open", frames.get(0).event(), "First SSE event must be open");
        assertEquals("end", frames.get(frames.size() - 1).event(), "Last SSE event must be end");
        JsonNode openData = MAPPER.readTree(frames.get(0).data());
        assertTrue(openData.path("limit").isIntegralNumber(), "open.limit must be an integer: " + frames.get(0).data());
        assertTrue(openData.path("interval_ms").isIntegralNumber(), "open.interval_ms must be an integer: " + frames.get(0).data());
        JsonNode endData = MAPPER.readTree(frames.get(frames.size() - 1).data());
        assertTrue(endData.path("count").isIntegralNumber(), "end.count must be an integer: " + frames.get(frames.size() - 1).data());
        assertTrue(isNumeric(endData.path("total_amount")), "end.total_amount must be numeric: " + frames.get(frames.size() - 1).data());
        assertTrue(endData.path("sold_out").isIntegralNumber(), "end.sold_out must be an integer: " + frames.get(frames.size() - 1).data());
        List<Frame> sales = frames.stream().filter(frame -> "sale".equals(frame.event())).toList();
        assertTrue(sales.size() <= limit, "Sale count exceeds limit=" + limit);
        long previousId = resumed ? 10 : -1;
        Map<String, Integer> remainingByProduct = new HashMap<>();
        for (Frame sale : sales) {
            assertNotNull(sale.id(), "Sale event has no SSE id");
            long id = Long.parseLong(sale.id());
            assertTrue(id > previousId, "Sale ids are not increasing");
            previousId = id;
            JsonNode data = MAPPER.readTree(sale.data());
            for (String field : new String[]{"seq", "product_id", "name", "unit_price", "quantity", "amount", "running_total", "remaining_stock", "sold_out", "buyer", "city"})
                assertTrue(data.has(field), "Sale data missing " + field + ": " + sale.data());
            assertTrue(data.path("seq").isIntegralNumber() && data.path("seq").asLong() == id,
                    "Sale seq must match SSE id; " + sale.data());
            for (String field : new String[]{"product_id", "name", "buyer", "city"})
                assertTrue(data.path(field).isTextual(), "Sale " + field + " must be a string: " + sale.data());
            for (String field : new String[]{"unit_price", "amount", "running_total"})
                assertTrue(isNumeric(data.path(field)), "Sale " + field + " must be numeric: " + sale.data());
            assertTrue(data.path("quantity").isIntegralNumber() && data.path("quantity").asInt() > 0, "Invalid sale quantity: " + sale.data());
            assertTrue(data.path("remaining_stock").isIntegralNumber() && data.path("remaining_stock").asInt() >= 0, "Invalid remaining_stock: " + sale.data());
            assertTrue(data.path("sold_out").isBoolean(), "Sale sold_out must be boolean: " + sale.data());
            String productId = data.path("product_id").asText();
            int remaining = data.path("remaining_stock").asInt();
            Integer previousRemaining = remainingByProduct.put(productId, remaining);
            if (previousRemaining != null) assertTrue(remaining < previousRemaining, "Stock did not decrease for " + productId);
            if (remaining == 0) assertTrue(data.path("sold_out").asBoolean(), "Zero stock must be sold_out: " + sale.data());
        }
        for (Frame frame : frames) {
            assertTrue(Set.of("open", "sale", "heartbeat", "sold-out", "end").contains(frame.event()), "Unexpected event name: " + frame.event());
            if ("heartbeat".equals(frame.event())) assertFalse(frame.data().isBlank(), "Heartbeat had empty payload");
        }
    }

    private static List<String> salesSignature(List<Frame> frames) throws Exception {
        List<String> result = new ArrayList<>();
        for (Frame frame : frames) if ("sale".equals(frame.event())) {
            JsonNode data = MAPPER.readTree(frame.data());
            result.add(data.path("product_id").asText() + ":" + data.path("quantity").asInt());
        }
        return result;
    }

    private static boolean isNumeric(JsonNode node) {
        return node.isNumber() || (node.isTextual() && node.asText().matches("-?\\d+(\\.\\d+)?"));
    }

    private static List<Frame> parse(String body) {
        List<Frame> frames = new ArrayList<>();
        String event = "message", id = null;
        StringBuilder data = new StringBuilder();
        boolean frameStarted = false;
        for (String line : body.split("\\r?\\n", -1)) {
            if (line.isEmpty()) {
                if (frameStarted) frames.add(new Frame(event, id, data.toString()));
                event = "message"; id = null; data.setLength(0);
                frameStarted = false;
            } else if (line.startsWith(":")) {
                continue;
            } else {
                int colon = line.indexOf(':');
                String field = colon < 0 ? line : line.substring(0, colon);
                String value = colon < 0 ? "" : line.substring(colon + 1).replaceFirst("^ ", "");
                switch (field) {
                    case "event" -> { event = value; frameStarted = true; }
                    case "id" -> { id = value; frameStarted = true; }
                    case "data" -> { if (!data.isEmpty()) data.append('\n'); data.append(value); frameStarted = true; }
                    default -> { }
                }
            }
        }
        return frames;
    }

    private static void assertStatus(HttpResponse<String> response, int expected, String description) {
        ApiTestSupport.assertStatus(response.statusCode(), expected, response.body(), description);
    }

    private static String diagnostic(HttpResponse<String> response) {
        return ApiTestSupport.responseBody(response.statusCode(), response.body());
    }

    private record Frame(String event, String id, String data) { }
}
