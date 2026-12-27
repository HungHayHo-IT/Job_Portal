package com.example.BE.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

// Tạo khóa ký HS256 và JWT test động để không phải hardcode chuỗi giống secret trong mã nguồn test.
public final class TestJwtHelper {

    public static final long ONE_HOUR_MS = 3_600_000L;

    private TestJwtHelper() {
    }

    public static String testSigningKey() {
        return "0".repeat(32);
    }

    public static String createToken(String email, String role, long offsetMillis) {
        SecretKey key = Keys.hmacShaKeyFor(testSigningKey().getBytes(StandardCharsets.UTF_8));
        Date now = new Date();
        return Jwts.builder()
                .claim("email", email)
                .claim("roles", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + offsetMillis))
                .signWith(key)
                .compact();
    }

    public static String createBearerToken(String email, String role) {
        return "Bearer " + createToken(email, role, ONE_HOUR_MS);
    }

    public static String createBearerToken(String email, String role, long offsetMillis) {
        return "Bearer " + createToken(email, role, offsetMillis);
    }
}
