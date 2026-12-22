package com.example.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;

public final class AuthTokenManager {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long FALLBACK_TOKEN_TTL_MILLIS = TimeUnit.MINUTES.toMillis(5);
    private static final long EXPIRY_SAFETY_MILLIS = TimeUnit.SECONDS.toMillis(30);
    private static final ConcurrentHashMap<Key, CachedToken> TOKENS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Key, Object> KEY_LOCKS = new ConcurrentHashMap<>();
    private AuthTokenManager() { }
    public static String login(RequestSpecification base, String email, String password, String role) {
        String baseUri = ApiConfig.baseUriFor(base);
        Key key = new Key(baseUri, role, email.toLowerCase(), fingerprint(password));
        CachedToken existing = TOKENS.get(key);
        if (existing != null && existing.validAt(System.currentTimeMillis())) {
            return existing.value;
        }
        synchronized (KEY_LOCKS.computeIfAbsent(key, ignored -> new Object())) {
            existing = TOKENS.get(key);
            if (existing != null && existing.validAt(System.currentTimeMillis())) {
                return existing.value;
            }
            if (existing != null) {
                invalidate(baseUri, role, email);
            }

            LoginResult result = requestLogin(base, email, password, role);
            if (result.response.statusCode() == 423 && "user".equalsIgnoreCase(role)) {
                for (ApiConfig.AccountCredentials fallback : ApiConfig.fallbackAccounts(role, password)) {
                    if (fallback.email().equalsIgnoreCase(email)) continue;
                    result = requestLogin(base, fallback.email(), fallback.password(), role + " fallback");
                    if (result.response.statusCode() != 423) break;
                }
            }
            if (result.response.statusCode() != 200) {
                invalidate(baseUri, role, email);
                throw new AssertionError("Login failed for role '" + role + "' (HTTP " + result.response.statusCode()
                        + "). Check the configured seed account, password, and whether the staging account is locked. "
                        + "Credentials and response body are omitted.");
            }
            String token = result.response.jsonPath().getString("access_token");
            if (token == null || token.isBlank()) {
                invalidate(baseUri, role, email);
                throw new AssertionError("Login succeeded for role '" + role + "' but access_token was missing; "
                        + ApiAssertions.summary(result.response));
            }
            CachedToken cached = new CachedToken(token, tokenExpiry(result.response, token));
            TOKENS.put(key, cached);
            return cached.value;
        }
    }
    public static void invalidate(String base, String role, String email) {
        TOKENS.keySet().removeIf(k -> k.baseUri.equals(base) && k.role.equals(role) && k.account.equalsIgnoreCase(email));
    }

    private static LoginResult requestLogin(RequestSpecification base, String email, String password, String role) {
        Response response = ApiClient.json(base, null)
                .body(Map.of("email", email, "password", password))
                .post("/users/login");
        return new LoginResult(response);
    }

    private static long tokenExpiry(Response response, String token) {
        long now = System.currentTimeMillis();
        long expiry = now + FALLBACK_TOKEN_TTL_MILLIS;
        try {
            Number expiresIn = response.jsonPath().get("expires_in");
            if (expiresIn != null && expiresIn.longValue() > 0) {
                expiry = now + TimeUnit.SECONDS.toMillis(expiresIn.longValue());
            }
        } catch (RuntimeException ignored) {
            // Some staging deployments omit expires_in.
        }
        Long jwtExpiry = jwtExpiry(token);
        if (jwtExpiry != null) expiry = Math.min(expiry, jwtExpiry);
        return expiry - EXPIRY_SAFETY_MILLIS;
    }

    private static Long jwtExpiry(String token) {
        try {
            String[] sections = token.split("\\.");
            if (sections.length < 2) return null;
            String payload = new String(Base64.getUrlDecoder().decode(sections[1]), StandardCharsets.UTF_8);
            Number exp = JSON.readTree(payload).path("exp").numberValue();
            return exp == null ? null : TimeUnit.SECONDS.toMillis(exp.longValue());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String fingerprint(String value) {
        try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private record Key(String baseUri, String role, String account, String credentialFingerprint) { }
    private record CachedToken(String value, long expiresAtMillis) {
        boolean validAt(long now) { return now < expiresAtMillis; }
    }
    private record LoginResult(Response response) { }
}
