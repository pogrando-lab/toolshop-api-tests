package com.example.support.ui;

import java.util.UUID;

/** Small factory for deterministic UI fixtures and isolated user identities. */
public final class TestDataFactory {
    private TestDataFactory() { }

    public static String uniqueEmail() {
        return "ui." + UUID.randomUUID() + "@example.invalid";
    }

    public static String searchTerm() {
        return "pliers";
    }
}
