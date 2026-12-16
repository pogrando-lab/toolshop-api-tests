package com.example.support;

/** Represents a single parsed Server-Sent Events (SSE) frame. */
public record SseFrame(String event, String id, String data) {
}
