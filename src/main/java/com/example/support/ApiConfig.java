package com.example.support;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import io.restassured.specification.RequestSpecification;

public final class ApiConfig {
    private static final String DEFAULT_BASE_URI = "https://api.practicesoftwaretesting.com";
    private static final Properties LOCAL = loadLocal();
    private static final Map<RequestSpecification, String> SPEC_URIS = Collections.synchronizedMap(new WeakHashMap<>());
    private ApiConfig() { }
    public static String baseUri(String module) {
        return module == null
                ? setting("api.baseUri", "API_BASE_URI", DEFAULT_BASE_URI)
                : setting(module + ".baseUri", env(module, "BASE_URI"), "api.baseUri", "API_BASE_URI", DEFAULT_BASE_URI);
    }
    static void register(RequestSpecification spec, String uri) { SPEC_URIS.put(spec, uri); }
    static String baseUriFor(RequestSpecification spec) { return SPEC_URIS.getOrDefault(spec, baseUri(null)); }
    public static int timeout(String module, String direction, int fallback) {
        String value = setting(module + "." + direction + ".timeout.ms", env(module, direction, "TIMEOUT_MS"),
                "api." + direction + ".timeout.ms", env("API", direction, "TIMEOUT_MS"), Integer.toString(fallback));
        try { int n = Integer.parseInt(value); if (n > 0) return n; }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Invalid timeout configuration for " + module, e); }
        throw new IllegalArgumentException("Timeout must be positive for " + module);
    }
    public static String accountSetting(String module, String role, String field, String fallback) {
        String safeFallback = "password".equalsIgnoreCase(field) ? "" : fallback;
        String property = "api." + role + "." + field;
        String environment = env("API", role, field);
        String value = module == null
                ? setting(property, environment, safeFallback)
                : setting(module + "." + role + "." + field, env(module, role, field), property, environment, safeFallback);
        if ("password".equalsIgnoreCase(field) && (value == null || value.isBlank()))
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "Seed account credentials absent; configure -Dapi." + role + ".password, " + env("API", role, field) + " or application-local.properties");
        return value;
    }

    public static List<AccountCredentials> fallbackAccounts(String role, String primaryPassword) {
        if (!"user".equalsIgnoreCase(role)) return List.of();
        List<AccountCredentials> accounts = new ArrayList<>();
        String firstEmail = setting("api.user.fallback.email", "API_USER_FALLBACK_EMAIL", "customer2@practicesoftwaretesting.com");
        String firstPassword = setting("api.user.fallback.password", "API_USER_FALLBACK_PASSWORD", primaryPassword);
        if (!firstEmail.isBlank()) accounts.add(new AccountCredentials(firstEmail, firstPassword));
        String secondEmail = setting("api.user.fallback2.email", "API_USER_FALLBACK2_EMAIL", "");
        String secondPassword = setting("api.user.fallback2.password", "API_USER_FALLBACK2_PASSWORD", primaryPassword);
        if (!secondEmail.isBlank()) accounts.add(new AccountCredentials(secondEmail, secondPassword));
        return List.copyOf(accounts);
    }

    public record AccountCredentials(String email, String password) { }

    private static String setting(
            String moduleProperty,
            String moduleEnvironment,
            String globalProperty,
            String globalEnvironment,
            String fallback
    ) {
        String value = nonBlank(System.getProperty(moduleProperty));
        if (value != null) return value;
        value = nonBlank(System.getProperty(globalProperty));
        if (value != null) return value;
        value = nonBlank(System.getenv(moduleEnvironment));
        if (value != null) return value;
        value = nonBlank(System.getenv(globalEnvironment));
        if (value != null) return value;
        value = nonBlank(LOCAL.getProperty(moduleProperty));
        if (value != null) return value;
        value = nonBlank(LOCAL.getProperty(globalProperty));
        return value == null ? fallback : value;
    }

    public static String setting(String property, String variable, String fallback) {
        String value = nonBlank(System.getProperty(property));
        if (value != null) return value;
        value = nonBlank(System.getenv(variable));
        if (value != null) return value;
        value = nonBlank(LOCAL.getProperty(property));
        return value == null ? fallback : value;
    }
    public static String defaultAccountEmail(String role) {
        return "admin".equalsIgnoreCase(role) ? "admin@practicesoftwaretesting.com" : "customer@practicesoftwaretesting.com";
    }
    public static String testPassword(String purpose) { return purpose + "!" + java.util.UUID.randomUUID().toString().substring(0, 8) + "A9"; }
    public static String testPasswordFor(String identity) { return "Temp!" + java.util.UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().substring(0, 12) + "A9"; }
    private static String env(String... parts) { return String.join("_", parts).replace('.', '_').toUpperCase(); }
    private static String nonBlank(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private static Properties loadLocal() {
        Properties p = new Properties();
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        try (InputStream in = loader == null ? ApiConfig.class.getClassLoader().getResourceAsStream("application-local.properties")
                : loader.getResourceAsStream("application-local.properties")) {
            if (in != null) p.load(in);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load classpath application-local.properties", e);
        }
        Path path = Path.of(".", "application-local.properties");
        if (Files.isRegularFile(path)) try (InputStream in = Files.newInputStream(path)) { p.load(in); }
        catch (Exception e) { throw new IllegalStateException("Cannot load ./application-local.properties", e); }
        return p;
    }
}
