package com.example.support;

import java.util.ArrayList;
import java.util.List;

/** Incremental parser for Server-Sent Events (SSE) response bodies. */
public final class SseParser {
    private SseParser() { }

    public static List<SseFrame> parse(String body) {
        List<SseFrame> frames = new ArrayList<>();
        String event = "message";
        String id = null;
        StringBuilder data = new StringBuilder();
        boolean frameStarted = false;
        for (String line : body.split("\\r?\\n", -1)) {
            if (line.isEmpty()) {
                if (frameStarted) {
                    frames.add(new SseFrame(event, id, data.toString()));
                }
                event = "message";
                id = null;
                data.setLength(0);
                frameStarted = false;
            } else if (!line.startsWith(":")) {
                int colon = line.indexOf(':');
                String field = colon < 0 ? line : line.substring(0, colon);
                String value = colon < 0 ? "" : line.substring(colon + 1).replaceFirst("^ ", "");
                switch (field) {
                    case "event" -> {
                        event = value;
                        frameStarted = true;
                    }
                    case "id" -> {
                        id = value;
                        frameStarted = true;
                    }
                    case "data" -> {
                        if (!data.isEmpty()) {
                            data.append('\n');
                        }
                        data.append(value);
                        frameStarted = true;
                    }
                    default -> { }
                }
            }
        }
        return frames;
    }
}
