package com.example.support;

import org.testng.Assert;
import org.testng.SkipException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

/**
 * TestNG assertion helpers for grouped checks (assertAll), skipping tests,
 * transient network retries in cleanup, and (expected, actual) assertions.
 */
public final class TestChecks {
    @FunctionalInterface
    public interface Executable {
        void execute() throws Throwable;
    }

    private TestChecks() {
    }

    public static <T> T retryNetwork(int maxAttempts, Supplier<T> action) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return action.get();
            } catch (RuntimeException error) {
                if (!isTransientNetworkError(error) || attempt == maxAttempts) {
                    throw error;
                }
                last = error;
                try {
                    Thread.sleep(500L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw error;
                }
            }
        }
        throw last;
    }

    private static boolean isTransientNetworkError(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof java.io.IOException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    public static void assumeTrue(boolean condition, String message) {
        if (!condition) {
            throw new SkipException(message);
        }
    }

    public static void assertAll(String heading, Executable... executables) {
        assertAll(heading, List.of(executables));
    }

    public static void assertAll(Executable... executables) {
        assertAll("Assertions", List.of(executables));
    }

    public static void assertAll(String heading, Collection<Executable> executables) {
        List<Throwable> failures = new ArrayList<>();
        for (Executable executable : executables) {
            try {
                executable.execute();
            } catch (Throwable error) {
                failures.add(error);
            }
        }
        if (failures.isEmpty()) {
            return;
        }
        StringBuilder message = new StringBuilder(heading)
                .append(" (").append(failures.size()).append(" failure(s)):");
        for (Throwable failure : failures) {
            message.append("\n - ").append(failure.getMessage() == null ? failure : failure.getMessage());
        }
        AssertionError combined = new AssertionError(message.toString());
        failures.forEach(combined::addSuppressed);
        throw combined;
    }

    public static void assertEquals(Object expected, Object actual) {
        Assert.assertEquals(actual, expected);
    }

    public static void assertEquals(Object expected, Object actual, String message) {
        Assert.assertEquals(actual, expected, message);
    }

    public static void assertEquals(int expected, int actual) {
        Assert.assertEquals(actual, expected);
    }

    public static void assertEquals(int expected, int actual, String message) {
        Assert.assertEquals(actual, expected, message);
    }

    public static void assertEquals(long expected, long actual) {
        Assert.assertEquals(actual, expected);
    }

    public static void assertEquals(long expected, long actual, String message) {
        Assert.assertEquals(actual, expected, message);
    }

    public static void assertEquals(boolean expected, boolean actual, String message) {
        Assert.assertEquals(actual, expected, message);
    }

    public static void assertTrue(boolean condition) {
        Assert.assertTrue(condition);
    }

    public static void assertTrue(boolean condition, String message) {
        Assert.assertTrue(condition, message);
    }

    public static void assertFalse(boolean condition) {
        Assert.assertFalse(condition);
    }

    public static void assertFalse(boolean condition, String message) {
        Assert.assertFalse(condition, message);
    }

    public static void assertNotNull(Object actual) {
        Assert.assertNotNull(actual);
    }

    public static void assertNotNull(Object actual, String message) {
        Assert.assertNotNull(actual, message);
    }

    public static void assertNull(Object actual) {
        Assert.assertNull(actual);
    }

    public static void assertNull(Object actual, String message) {
        Assert.assertNull(actual, message);
    }

    public static void fail(String message) {
        Assert.fail(message);
    }
}
